package com.transport.tms.service.fleet.fleetImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.transport.tms.service.fleet.ImageCompressionUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utilitaires partagés pour l'extraction OCR via Anthropic Vision :
 * - Appel API déterministe (temperature = 0)
 * - Correction automatique d'orientation (EXIF + rotation 90°/180°/270° via OpenCV)
 * - Amélioration contraste thermique (CLAHE) et double-vérification des dates ambiguës
 * - Parsing strict des dates au format européen DD/MM/YYYY
 */
@Slf4j
final class AnthropicOcrSupport {

    private static final String ANTHROPIC_URL = "https://api.anthropic.com/v1/messages";
    private static final String ANTHROPIC_VERSION = "2023-06-01";

    private static final Pattern ISO_DATE_PATTERN =
            Pattern.compile("(?:^|\\D)((?:19|20)\\d{2})[/.-](\\d{1,2})[/.-](\\d{1,2})(?:\\D|$)");
    private static final Pattern EU_DATE_PATTERN =
            Pattern.compile("(?:^|\\D)(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{2,4})(?:\\D|$)");
    private static final Pattern NAMED_MONTH_PATTERN =
            Pattern.compile("(\\d{1,2})\\s+([a-zA-Z\\p{L}.]{3,12})\\s+(\\d{2,4})");

    private static final Map<String, Integer> MONTH_NAMES = buildMonthMap();

    static final String ORIENTATION_FIELD_INSTRUCTION =
            "- 'topEdge' : indique quel bord de l'image correspond au HAUT du ticket/texte : " +
            "'TOP' (le texte est droit, lisible normalement de gauche à droite), " +
            "'RIGHT' (le ticket est couché, le haut du ticket est à DROITE et les lignes se lisent de haut en bas), " +
            "'LEFT' (le ticket est couché, le haut du ticket est à GAUCHE et les lignes se lisent de bas en haut), " +
            "'BOTTOM' (le ticket est à l'envers, tête en bas).\n";

    private AnthropicOcrSupport() {}

    static class ExtractionResult {
        final JsonNode json;
        final byte[] uprightImageBytes; // null pour PDF

        ExtractionResult(JsonNode json, byte[] uprightImageBytes) {
            this.json = json;
            this.uprightImageBytes = uprightImageBytes;
        }
    }

    /**
     * Exécute l'extraction Vision avec détection et correction automatique d'orientation.
     * Si le ticket n'est pas droit (topEdge != TOP), l'image est pivotée avec OpenCV,
     * améliorée (CLAHE) et ré-analysée (jusqu'à 2 corrections de rotation).
     */
    static ExtractionResult extractWithAutoOrientation(
            RestTemplate restTemplate,
            ObjectMapper objectMapper,
            String apiKey,
            String model,
            byte[] rawBytes,
            String mimeType,
            boolean isPdf,
            String prompt) throws Exception {

        if (isPdf) {
            JsonNode pdfJson = callAnthropicVision(
                    restTemplate, objectMapper, apiKey, model,
                    rawBytes, "application/pdf", true, prompt);
            return new ExtractionResult(pdfJson, null);
        }

        byte[] currentBytes = ImageCompressionUtil.prepareForOcr(rawBytes);
        String effectiveMime = "image/jpeg";

        JsonNode json = callAnthropicVision(
                restTemplate, objectMapper, apiKey, model,
                currentBytes, effectiveMime, false, prompt);

        for (int attempt = 0; attempt < 2; attempt++) {
            String topEdge = getTextNode(json, "topEdge");
            int rotation = rotationForTopEdge(topEdge);
            if (rotation == 0) {
                break;
            }
            log.info("Ticket orienté (topEdge='{}'), rotation automatique de {}° + amélioration contraste (essai {})",
                    topEdge, rotation, attempt + 1);

            byte[] rotated = ImageCompressionUtil.rotateForOcr(currentBytes, rotation);
            currentBytes = ImageCompressionUtil.enhanceForOcr(rotated);
            json = callAnthropicVision(
                    restTemplate, objectMapper, apiKey, model,
                    currentBytes, effectiveMime, false, prompt);
        }

        return new ExtractionResult(json, currentBytes);
    }

    /**
     * Si la date est manquante, antérieure à l'année en cours, future, ou incohérente
     * entre rawDate et dateIso, effectue une passe dédiée sur l'image améliorée (CLAHE)
     * pour relire chiffre par chiffre la date et l'heure imprimées.
     */
    static DateResolution resolveAndVerifyDate(
            RestTemplate restTemplate,
            ObjectMapper objectMapper,
            String apiKey,
            String model,
            byte[] uprightImageBytes,
            String rawDateText,
            String isoDateText,
            String timeText,
            String modelDateConfidence,
            String modelDateWarning) {

        LocalDate fromRaw = parseDateString(rawDateText);
        LocalDate fromIso = parseDateString(isoDateText);

        // Priorité absolue à la transcription brute (rawDate) parsée en DD/MM/YYYY côté Java
        LocalDate resolved = (fromRaw != null) ? fromRaw : fromIso;
        LocalTime resolvedTime = parseTimeString(timeText);
        String confidence = normalizeConfidence(modelDateConfidence, resolved);
        String warning = modelDateWarning;

        int currentYear = LocalDate.now().getYear();
        boolean rawIsoMismatch = (fromRaw != null && fromIso != null && !fromRaw.equals(fromIso));
        boolean suspiciousYear = (resolved != null && (resolved.getYear() < currentYear || resolved.isAfter(LocalDate.now())));
        boolean needsVerification = (uprightImageBytes != null)
                && (resolved == null || rawIsoMismatch || suspiciousYear || !"HIGH".equals(confidence));

        if (needsVerification) {
            try {
                log.info("Vérification ciblée de la date (initiale raw='{}', iso='{}', résolue={})",
                        rawDateText, isoDateText, resolved);

                byte[] enhanced = ImageCompressionUtil.enhanceForOcr(uprightImageBytes);
                String verifyPrompt =
                        "Lis UNIQUEMENT la date et l'heure de la transaction/paiement sur ce ticket (image droite améliorée). " +
                        "Renvoie UNIQUEMENT un objet JSON valide, sans markdown, avec ces clés :\n" +
                        "- 'rawDate' : recopie CARACTÈRE PAR CARACTÈRE la date imprimée telle qu'elle apparaît sur le ticket " +
                        "(ex: '11/12/2026', '07/12/2026', '12.11.26'), sans changer l'ordre des chiffres ni le format. null si absente.\n" +
                        "- 'dateIso' : la date convertie au format YYYY-MM-DD. RÈGLE EUROPÉENNE STRICTE : le premier nombre est le JOUR (DD), " +
                        "le deuxième est le MOIS (MM), le troisième est l'ANNÉE (YYYY). Ne confonds jamais jour et mois.\n" +
                        "- 'time' : l'heure de la transaction au format HH:mm ('00:00' si absente).\n" +
                        "- 'confidence' : 'HIGH' si tous les chiffres (surtout l'année : 4 vs 5 vs 6) sont parfaitement lisibles, 'LOW' sinon.\n" +
                        "CONSIGNES CRITIQUES :\n" +
                        "1) Examine très attentivement le dernier chiffre de l'année (ne confonds pas '6' avec '5' ou '4' ou '8').\n" +
                        "2) Si un numéro de transaction/ticket contient une date au format YYYYMMDD (ex: 20261207...), utilise-la pour confirmer.\n" +
                        "3) En cas de ticket d'autoroute avec Entrée et Sortie, prends la date de SORTIE / PAIEMENT, et ignore les dates de carte bancaire ou 'Non Rilevabile'.";

                JsonNode verifyJson = callAnthropicVision(
                        restTemplate, objectMapper, apiKey, model,
                        enhanced, "image/jpeg", false, verifyPrompt);

                String vRaw = getTextNode(verifyJson, "rawDate");
                String vIso = getTextNode(verifyJson, "dateIso");
                String vTime = getTextNode(verifyJson, "time");
                String vConf = getTextNode(verifyJson, "confidence");

                LocalDate vFromRaw = parseDateString(vRaw);
                LocalDate vFromIso = parseDateString(vIso);
                LocalDate verified = (vFromRaw != null) ? vFromRaw : vFromIso;

                log.info("Résultat vérification date : vRaw='{}', vIso='{}', verified={}, conf='{}'",
                        vRaw, vIso, verified, vConf);

                if (verified != null) {
                    if (resolved == null) {
                        resolved = verified;
                        confidence = "HIGH".equalsIgnoreCase(vConf) ? "HIGH" : "LOW";
                        warning = null;
                    } else if (!verified.equals(resolved)) {
                        // La passe améliorée (CLAHE) prévaut si elle lit une date plausible
                        boolean verifiedPlausible = !verified.isBefore(LocalDate.of(2010, 1, 1))
                                && !verified.isAfter(LocalDate.now());
                        if (verifiedPlausible) {
                            resolved = verified;
                            confidence = "HIGH".equalsIgnoreCase(vConf) ? "HIGH" : "LOW";
                            warning = null;
                        }
                    } else if (rawIsoMismatch && "HIGH".equalsIgnoreCase(vConf)) {
                        confidence = "HIGH";
                        warning = null;
                    }
                }

                if (resolvedTime.equals(LocalTime.MIDNIGHT) && vTime != null) {
                    resolvedTime = parseTimeString(vTime);
                }
            } catch (Exception e) {
                log.warn("Échec de la vérification ciblée de date: {}", e.getMessage());
            }
        }

        if (resolved == null) {
            confidence = "NONE";
            warning = "Aucune date d'opération détectée sur le ticket.";
        } else if (resolved.isAfter(LocalDate.now())) {
            confidence = "LOW";
            warning = appendWarning(warning, "Date dans le futur détectée (" + resolved + ").");
        } else if (resolved.isBefore(LocalDate.of(2010, 1, 1))) {
            confidence = "LOW";
            warning = appendWarning(warning, "Date trop ancienne détectée (" + resolved + ").");
        }

        return new DateResolution(resolved, resolvedTime, confidence, warning);
    }

    static class DateResolution {
        final LocalDate date;
        final LocalTime time;
        final String confidence;
        final String warning;

        DateResolution(LocalDate date, LocalTime time, String confidence, String warning) {
            this.date = date;
            this.time = time;
            this.confidence = confidence;
            this.warning = warning;
        }
    }

    static JsonNode callAnthropicVision(
            RestTemplate restTemplate,
            ObjectMapper objectMapper,
            String apiKey,
            String model,
            byte[] fileBytes,
            String mimeType,
            boolean isPdf,
            String prompt) throws Exception {

        String base64Data = Base64.getEncoder().encodeToString(fileBytes);

        String cleanKey = apiKey != null ? apiKey.trim().replaceAll("^[\"']|[\"']$", "") : "";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-api-key", cleanKey);
        headers.set("anthropic-version", ANTHROPIC_VERSION);
        if (isPdf) {
            headers.set("anthropic-beta", "pdfs-2024-09-25");
        }

        Map<String, Object> source = new HashMap<>();
        source.put("type", "base64");
        source.put("media_type", isPdf ? "application/pdf" : mimeType);
        source.put("data", base64Data);

        Map<String, Object> fileContent = new HashMap<>();
        fileContent.put("type", isPdf ? "document" : "image");
        fileContent.put("source", source);

        Map<String, Object> textContent = new HashMap<>();
        textContent.put("type", "text");
        textContent.put("text", prompt);

        Map<String, Object> message = new HashMap<>();
        message.put("role", "user");
        message.put("content", List.of(fileContent, textContent));

        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("max_tokens", 1024);
        body.put("temperature", 0.0);
        body.put("messages", List.of(message));

        HttpEntity<Map<String, Object>> requestEntity = new HttpEntity<>(body, headers);
        ResponseEntity<String> response;
        try {
            response = restTemplate.postForEntity(ANTHROPIC_URL, requestEntity, String.class);
        } catch (org.springframework.web.client.HttpClientErrorException.Unauthorized e) {
            throw new IllegalStateException(
                    "Clé API Anthropic invalide ou expirée (HTTP 401). Vérifiez la variable d'environnement ANTHROPIC_API_KEY du processus qui exécute le backend.",
                    e
            );
        }

        JsonNode rootNode = objectMapper.readTree(response.getBody());
        if (rootNode.has("error")) {
            String errMsg = rootNode.path("error").path("message").asText("Erreur inconnue de l'API");
            throw new IllegalStateException("Erreur API IA : " + errMsg);
        }

        JsonNode contentNode = rootNode.path("content");
        if (contentNode.isMissingNode() || contentNode.isEmpty()) {
            throw new IllegalStateException("Réponse vide de l'IA.");
        }

        String assistantReply = contentNode.get(0).path("text").asText();
        assistantReply = assistantReply
                .replaceAll("(?s)^```json\\s*", "")
                .replaceAll("(?s)^```\\s*", "")
                .replaceAll("(?s)\\s*```$", "")
                .trim();

        log.debug("Anthropic raw JSON reply: {}", assistantReply);
        return objectMapper.readTree(assistantReply);
    }

    static int rotationForTopEdge(String topEdge) {
        if (topEdge == null) {
            return 0;
        }
        return switch (topEdge.trim().toUpperCase(Locale.ROOT)) {
            case "RIGHT" -> 270;  // 90° anti-horaire pour ramener le bord droit en haut
            case "LEFT" -> 90;    // 90° horaire pour ramener le bord gauche en haut
            case "BOTTOM" -> 180; // 180° pour remettre à l'endroit
            default -> 0;
        };
    }

    /**
     * Parse une chaîne de date en privilégiant strictement l'ordre européen DD/MM/YYYY,
     * tout en supportant ISO YYYY-MM-DD et les mois en toutes lettres (FR/IT/ES/EN/DE).
     */
    static LocalDate parseDateString(String text) {
        if (text == null || text.trim().isEmpty() || "null".equalsIgnoreCase(text.trim())) {
            return null;
        }
        String clean = text.trim();

        // 1. Format ISO YYYY-MM-DD / YYYY/MM/DD / YYYY.MM.DD
        Matcher isoMatcher = ISO_DATE_PATTERN.matcher(clean);
        if (isoMatcher.find()) {
            try {
                int year = Integer.parseInt(isoMatcher.group(1));
                int month = Integer.parseInt(isoMatcher.group(2));
                int day = Integer.parseInt(isoMatcher.group(3));
                return LocalDate.of(year, month, day);
            } catch (Exception ignored) {}
        }

        // 2. Format européen DD/MM/YYYY ou DD/MM/YY (séparateurs /, -, .)
        Matcher euMatcher = EU_DATE_PATTERN.matcher(clean);
        if (euMatcher.find()) {
            int first = Integer.parseInt(euMatcher.group(1));
            int second = Integer.parseInt(euMatcher.group(2));
            int year = Integer.parseInt(euMatcher.group(3));
            if (year < 100) {
                year += 2000;
            }
            try {
                return LocalDate.of(year, second, first);
            } catch (Exception e) {
                // Fallback uniquement si le second nombre > 12 (date manifestement MM/DD/YYYY)
                if (second > 12 && first >= 1 && first <= 12) {
                    try {
                        return LocalDate.of(year, first, second);
                    } catch (Exception ignored) {}
                }
            }
        }

        // 3. Mois textuel (ex: 12 nov 2026, 07 déc. 2026, 11 dic 2026)
        String normalized = Normalizer.normalize(clean.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        Matcher monthMatcher = NAMED_MONTH_PATTERN.matcher(normalized);
        if (monthMatcher.find()) {
            try {
                int day = Integer.parseInt(monthMatcher.group(1));
                String monthToken = monthMatcher.group(2).replace(".", "");
                int year = Integer.parseInt(monthMatcher.group(3));
                if (year < 100) {
                    year += 2000;
                }
                Integer month = MONTH_NAMES.get(monthToken);
                if (month != null) {
                    return LocalDate.of(year, month, day);
                }
            } catch (Exception ignored) {}
        }

        return null;
    }

    static LocalTime parseTimeString(String rawTime) {
        if (rawTime == null || rawTime.trim().isEmpty() || "null".equalsIgnoreCase(rawTime.trim())) {
            return LocalTime.MIDNIGHT;
        }
        String clean = rawTime.trim();
        for (String pattern : List.of("HH:mm", "H:mm", "HH:mm:ss", "H:mm:ss")) {
            try {
                return LocalTime.parse(clean, DateTimeFormatter.ofPattern(pattern));
            } catch (Exception ignored) {}
        }
        Matcher m = Pattern.compile("(\\d{1,2})[:hH](\\d{2})").matcher(clean);
        if (m.find()) {
            try {
                return LocalTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
            } catch (Exception ignored) {}
        }
        return LocalTime.MIDNIGHT;
    }

    static BigDecimal getBigDecimalNode(JsonNode node, String fieldName) {
        JsonNode field = node.path(fieldName);
        if (field.isMissingNode() || field.isNull()) {
            return null;
        }
        String raw = field.asText();
        if (raw == null || raw.isBlank() || "null".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        String cleaned = raw.replace(",", ".").replaceAll("[^0-9.-]", "");
        if (cleaned.isEmpty() || "-".equals(cleaned) || ".".equals(cleaned)) {
            return null;
        }
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String getTextNode(JsonNode node, String fieldName) {
        JsonNode field = node.path(fieldName);
        if (field.isMissingNode() || field.isNull()) {
            return null;
        }
        String value = field.asText();
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed)) ? null : trimmed;
    }

    private static String normalizeConfidence(String modelConfidence, LocalDate resolved) {
        if (resolved == null) {
            return "NONE";
        }
        if (modelConfidence == null || modelConfidence.isBlank() || "NONE".equalsIgnoreCase(modelConfidence)) {
            return "HIGH";
        }
        return modelConfidence.trim().toUpperCase(Locale.ROOT);
    }

    private static String appendWarning(String existing, String extra) {
        if (existing == null || existing.isBlank() || "null".equalsIgnoreCase(existing)) {
            return extra;
        }
        return existing + " | " + extra;
    }

    private static Map<String, Integer> buildMonthMap() {
        Map<String, Integer> map = new HashMap<>();
        // Français, Anglais, Italien, Espagnol, Allemand
        map.put("jan", 1); map.put("janv", 1); map.put("janvier", 1); map.put("january", 1); map.put("gen", 1); map.put("gennaio", 1); map.put("ene", 1); map.put("enero", 1); map.put("januar", 1);
        map.put("feb", 2); map.put("fev", 2); map.put("fevr", 2); map.put("fevrier", 2); map.put("february", 2); map.put("febbraio", 2); map.put("febrero", 2); map.put("februar", 2);
        map.put("mar", 3); map.put("mars", 3); map.put("march", 3); map.put("marzo", 3); map.put("marz", 3);
        map.put("avr", 4); map.put("avril", 4); map.put("apr", 4); map.put("april", 4); map.put("aprile", 4); map.put("abr", 4); map.put("abril", 4);
        map.put("mai", 5); map.put("may", 5); map.put("mag", 5); map.put("maggio", 5); map.put("mayo", 5);
        map.put("jun", 6); map.put("juin", 6); map.put("june", 6); map.put("giu", 6); map.put("giugno", 6); map.put("junio", 6); map.put("juni", 6);
        map.put("jul", 7); map.put("juil", 7); map.put("juillet", 7); map.put("july", 7); map.put("lug", 7); map.put("luglio", 7); map.put("julio", 7); map.put("juli", 7);
        map.put("aou", 8); map.put("aout", 8); map.put("aug", 8); map.put("august", 8); map.put("ago", 8); map.put("agosto", 8);
        map.put("sep", 9); map.put("sept", 9); map.put("septembre", 9); map.put("september", 9); map.put("set", 9); map.put("settembre", 9); map.put("septiembre", 9);
        map.put("oct", 10); map.put("octobre", 10); map.put("october", 10); map.put("ott", 10); map.put("ottobre", 10); map.put("octubre", 10); map.put("okt", 10); map.put("oktober", 10);
        map.put("nov", 11); map.put("novembre", 11); map.put("november", 11); map.put("noviembre", 11);
        map.put("dec", 12); map.put("decembre", 12); map.put("december", 12); map.put("dic", 12); map.put("dicembre", 12); map.put("diciembre", 12); map.put("dez", 12); map.put("dezember", 12);
        return map;
    }
}
