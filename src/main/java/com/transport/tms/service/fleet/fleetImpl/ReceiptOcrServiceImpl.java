package com.transport.tms.service.fleet.fleetImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.transport.tms.dto.fleet.response.OcrFuelResult;
import com.transport.tms.exception.InvalidOperationException;
import com.transport.tms.service.fleet.ReceiptOcrService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
@Slf4j
public class ReceiptOcrServiceImpl implements ReceiptOcrService {

    @Value("${anthropic.api-key:${tms.anthropic.api-key:}}")
    private String anthropicApiKey;

    // Nom du modèle externalisé, avec une valeur par défaut à jour (Haiku 4.5, supporte la vision)
    @Value("${tms.anthropic.model:claude-haiku-4-5-20251001}")
    private String anthropicModel;

    private final RestTemplate restTemplate = new RestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public OcrFuelResult extractFuelData(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new InvalidOperationException("L'image fournie est vide ou nulle.");
        }

        if (anthropicApiKey == null || anthropicApiKey.isEmpty()) {
            throw new InvalidOperationException("La clé API Anthropic n'est pas configurée.");
        }

        try {
            String mimeType = image.getContentType();
            boolean isPdf = "application/pdf".equalsIgnoreCase(mimeType);
            if (mimeType == null || (!mimeType.startsWith("image/") && !isPdf)) {
                mimeType = "image/jpeg";
            }

            int currentYear = LocalDate.now().getYear();
            String prompt =
                "Extrais les données de ce ticket de carburant. Renvoie UNIQUEMENT un objet JSON valide, sans markdown, sans commentaires, avec exactement ces clés :\n" +
                AnthropicOcrSupport.ORIENTATION_FIELD_INSTRUCTION +
                "- 'quantityLiters' : nombre de litres (lis exactement les chiffres visibles — ex: '88,89' => 88.89).\n" +
                "- 'totalCost' : montant TTC total (nombre décimal avec point. Ex: '200,00' => 200.00).\n" +
                "- 'tvaAmount' : montant TVA (nombre, 0 si non trouvé).\n" +
                "- 'rawDate' : recopie CARACTÈRE PAR CARACTÈRE la date EXACTE telle qu'imprimée sur le ticket (ex: '01/10/" + currentYear + "', '12/11/" + currentYear + "', '01/10/26'), SANS changer le format ni inverser jour/mois. null si absente.\n" +
                "- 'fillingDate' : date de la transaction au format standard YYYY-MM-DD. " +
                "RÈGLE CRITIQUE EUROPÉENNE (DD/MM/YYYY) : Le premier nombre est le JOUR, le second est le MOIS, le troisième est l'ANNÉE. " +
                "Lis l'année exacte chiffre par chiffre (distingue bien '6', '5', '4', '8'). " +
                "Exemple : '01/10/" + currentYear + "' signifie 1er octobre " + currentYear + " => '" + currentYear + "-10-01' (et SURTOUT PAS le 10 janvier). " +
                "Si aucune date n'est lisible, renvoie null.\n" +
                "- 'fillingTime' : heure exacte de la transaction au format HH:mm, ex: '08:57' ; si aucune heure n'est visible, renvoie '00:00'.\n" +
                "- 'fuelType' : type de carburant ('DIESEL', 'ESSENCE', 'GPL' ou 'ELECTRIQUE').\n" +
                "- 'receiptNumber' : numéro unique du ticket — RÈGLES STRICTES : " +
                "1) Cherche sous les libellés : 'N° de ticket', 'N. de ticket', 'N° transaction', 'N. de transac.', 'Ticket No', 'Bon n°', 'Reçu n°', 'FCx', 'Code', '#'. " +
                "2) Lis chaque caractère UN PAR UN de gauche à droite SANS sauter ni doubler aucun caractère. " +
                "3) Si aucun numéro de ticket/transaction n'est visible, renvoie null.";

            AnthropicOcrSupport.ExtractionResult extraction = AnthropicOcrSupport.extractWithAutoOrientation(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    image.getBytes(), mimeType, isPdf, prompt);
            JsonNode jsonResult = extraction.json;

            log.info("Anthropic raw response (Fuel): {}", jsonResult);

            AnthropicOcrSupport.DateResolution dateRes = AnthropicOcrSupport.resolveAndVerifyDate(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    extraction.uprightImageBytes,
                    AnthropicOcrSupport.getTextNode(jsonResult, "rawDate"),
                    AnthropicOcrSupport.getTextNode(jsonResult, "fillingDate"),
                    AnthropicOcrSupport.getTextNode(jsonResult, "fillingTime"),
                    "HIGH", null
            );
            LocalDateTime fillingDate = (dateRes.date != null)
                    ? LocalDateTime.of(dateRes.date, dateRes.time)
                    : null;

            return OcrFuelResult.builder()
                    .quantityLiters(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "quantityLiters"))
                    .totalCost(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "totalCost"))
                    .tvaAmount(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "tvaAmount"))
                    .fillingDate(fillingDate)
                    .fuelType(AnthropicOcrSupport.getTextNode(jsonResult, "fuelType"))
                    .receiptNumber(AnthropicOcrSupport.getTextNode(jsonResult, "receiptNumber"))
                    .build();

        } catch (Exception e) {
            log.error("Erreur lors de l'extraction OCR via Anthropic", e);
            throw new InvalidOperationException("Erreur lors de l'analyse du ticket: " + e.getMessage());
        }
    }

    public static LocalDate parseDateString(String text) {
        return AnthropicOcrSupport.parseDateString(text);
    }

    @Override
    public com.transport.tms.dto.fleet.response.OcrTollResult extractTollData(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new InvalidOperationException("L'image fournie est vide ou nulle.");
        }

        if (anthropicApiKey == null || anthropicApiKey.isEmpty()) {
            throw new InvalidOperationException("La clé API Anthropic n'est pas configurée.");
        }

        try {
            String mimeType = image.getContentType();
            boolean isPdf = "application/pdf".equalsIgnoreCase(mimeType);
            if (mimeType == null || (!mimeType.startsWith("image/") && !isPdf)) {
                mimeType = "image/jpeg";
            }

            int currentYear = LocalDate.now().getYear();
            String prompt =
                "Extrais les données de ce ticket de péage autoroutier (France, Italie, Espagne, Allemagne, Maroc, etc.). " +
                "Renvoie UNIQUEMENT un objet JSON valide, sans markdown, avec exactement ces clés :\n" +
                AnthropicOcrSupport.ORIENTATION_FIELD_INSTRUCTION +
                "- 'amountTTC' : montant TTC payé (nombre décimal avec point, ex: 8.90 ou 3.40).\n" +
                "- 'amountHT' : montant HT (nombre, 0 si non trouvé).\n" +
                "- 'tvaAmount' : montant TVA (nombre, 0 si non trouvé).\n" +
                "- 'tvaRate' : taux TVA en % (nombre, ex: 20.0, 0 si non trouvé).\n" +
                "- 'rawDate' : recopie CARACTÈRE PAR CARACTÈRE la date EXACTE telle qu'imprimée sur le ticket (ex: '11/12/" + currentYear + "', '07/12/" + currentYear + "', '01/10/26'), SANS changer le format ni inverser jour/mois. En cas d'Entrée (ENTRATA) et Sortie (USCITA), prends la date de SORTIE / PAIEMENT ('USCITA', 'DATA e ORA', 'Date:'). Ignore 'Non Rilevabile' et les dates de carte bancaire.\n" +
                "- 'receiptDate' : chaîne YYYY-MM-DD. RÈGLE EUROPÉENNE (DD/MM/YYYY) : le premier nombre est le JOUR, le deuxième est le MOIS, le troisième est l'ANNÉE. Lis l'année exacte chiffre par chiffre (distingue bien '6', '5', '4', '8'). Vérifie la cohérence si un numéro de ticket commence par YYYYMMDD.\n" +
                "- 'receiptTime' : chaîne HH:mm ('00:00' si absente).\n" +
                "- 'entree' : gare d'entrée / ENTRATA (chaîne, ignore 'Non Rilevabile', null si absente).\n" +
                "- 'sortie' : gare de sortie / USCITA / Gare (chaîne, null si absente).\n" +
                "- 'operator' : société (ex: ASF, VINCI, COFIROUTE, SANEF, APRR, ITP S.p.A., Autostrade, ADM, Toll Collect, chaîne).\n" +
                "- 'receiptNumber' : numéro unique de reçu/ticket tel qu'imprimé sur le ticket (ex: numéro sous 'TICKET A CONSERVER', 'N° de ticket', 'N. de transac.', 'Tr:', 'R2530...', ou code-barres si aucun autre numéro). Lis chaque caractère UN PAR UN sans confondre 0 et O ni doubler de chiffre ; null si absent.";

            AnthropicOcrSupport.ExtractionResult extraction = AnthropicOcrSupport.extractWithAutoOrientation(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    image.getBytes(), mimeType, isPdf, prompt);
            JsonNode jsonResult = extraction.json;

            log.info("Anthropic raw response (Toll): {}", jsonResult);

            AnthropicOcrSupport.DateResolution dateRes = AnthropicOcrSupport.resolveAndVerifyDate(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    extraction.uprightImageBytes,
                    AnthropicOcrSupport.getTextNode(jsonResult, "rawDate"),
                    AnthropicOcrSupport.getTextNode(jsonResult, "receiptDate"),
                    AnthropicOcrSupport.getTextNode(jsonResult, "receiptTime"),
                    "HIGH", null
            );
            LocalDateTime receiptDate = (dateRes.date != null)
                    ? LocalDateTime.of(dateRes.date, dateRes.time)
                    : null;

            return com.transport.tms.dto.fleet.response.OcrTollResult.builder()
                    .amountTTC(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "amountTTC"))
                    .amountHT(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "amountHT"))
                    .tvaAmount(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "tvaAmount"))
                    .tvaRate(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "tvaRate"))
                    .receiptDate(receiptDate)
                    .entree(AnthropicOcrSupport.getTextNode(jsonResult, "entree"))
                    .sortie(AnthropicOcrSupport.getTextNode(jsonResult, "sortie"))
                    .receiptNumber(AnthropicOcrSupport.getTextNode(jsonResult, "receiptNumber"))
                    .operator(AnthropicOcrSupport.getTextNode(jsonResult, "operator"))
                    .build();

        } catch (Exception e) {
            log.error("Erreur lors de l'extraction OCR via Anthropic (Péage)", e);
            throw new InvalidOperationException("Erreur lors de l'analyse du ticket de péage: " + e.getMessage());
        }
    }

    @Override
    public com.transport.tms.dto.fleet.response.OcrPieceResult extractPieceData(MultipartFile image) {
        validateImageAndKey(image);

        try {
            String mimeType = resolveMimeType(image, false);
            String prompt = "Extrais les données de cette facture/ticket de pièce de rechange. Renvoie UNIQUEMENT un objet JSON valide, sans markdown, avec exactement ces clés :\n" +
                    AnthropicOcrSupport.ORIENTATION_FIELD_INSTRUCTION +
                    "- 'name' (chaîne de caractères, désignation de la pièce)\n" +
                    "- 'brand' (chaîne de caractères, marque, ex: Bosch)\n" +
                    "- 'unitCost' (nombre, coût unitaire, 0 si non trouvé)\n" +
                    "- 'amountHT' (nombre, montant HT, 0 si non trouvé)\n" +
                    "- 'tvaAmount' (nombre, montant TVA, 0 si non trouvé)\n" +
                    "- 'tvaRate' (nombre, taux TVA en %, ex: 19.0, 0 si non trouvé)";

            JsonNode jsonResult = AnthropicOcrSupport.extractWithAutoOrientation(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    image.getBytes(), mimeType, false, prompt).json;

            log.info("Anthropic raw response (PieceRechange): {}", jsonResult);

            return com.transport.tms.dto.fleet.response.OcrPieceResult.builder()
                    .name(AnthropicOcrSupport.getTextNode(jsonResult, "name"))
                    .brand(AnthropicOcrSupport.getTextNode(jsonResult, "brand"))
                    .unitCost(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "unitCost"))
                    .amountHT(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "amountHT"))
                    .tvaAmount(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "tvaAmount"))
                    .tvaRate(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "tvaRate"))
                    .build();

        } catch (Exception e) {
            log.error("Erreur lors de l'extraction OCR via Anthropic (PieceRechange)", e);
            throw new InvalidOperationException("Erreur lors de l'analyse du ticket: " + e.getMessage());
        }
    }

    @Override
    public com.transport.tms.dto.fleet.response.OcrMissionResult extractMissionData(MultipartFile image) {
        validateImageAndKey(image);

        try {
            String mimeType = resolveMimeType(image, false);
            int currentYear = LocalDate.now().getYear();
            String prompt =
                "Analyse ce document de transport (ordre de mission, bon de commande, fiche Amazon Relay, email de transport, screenshot d'application logistique, etc.). " +
                "Extrais toutes les informations disponibles et renvoie UNIQUEMENT un objet JSON valide, sans markdown, avec exactement ces clés : " +
                "'title' (chaîne, ex: numéro de chargement ou référence, comme '1135PDCHP' ou 'Mission Paris-Lyon'), " +
                "'departureLocation' (chaîne, ville ou adresse complète de départ, ex: 'XOR4 Saint Sauveur, Hauts-de-France'), " +
                "'arrivalLocation' (chaîne, ville ou adresse complète d'arrivée, ex: 'BCN8 Sabadell, Barcelona'), " +
                "'plannedDeparture' (chaîne au format ISO 8601 YYYY-MM-DDTHH:mm:ss, date et heure de départ. IMPORTANT : nous sommes en " + currentYear + ". Si l'année n'est pas explicitement écrite sur le document comme sur Amazon Relay ex: 'sam., sept. 12', utilise OBLIGATOIREMENT l'année " + currentYear + "), " +
                "'plannedReturn' (chaîne au format ISO 8601 YYYY-MM-DDTHH:mm:ss si date de retour/arrivée visible, sinon null. Même consigne pour l'année : utilise " + currentYear + " si omise), " +
                "'revenue' (nombre décimal avec point comme séparateur décimal — ATTENTION : si tu vois '€2698,99' ou '2698,99' le montant est 2698.99 (deux-mille-six-cent-quatre-vingt-dix-huit euros quatre-vingt-dix-neuf cents), si tu vois '€698,99' c'est 698.99. La virgule est le séparateur décimal en format européen. Lis TOUS les chiffres avant la virgule, ne coupe pas le montant. Exemple Amazon Relay: '€2698,99' => 2698.99, '€1 234,56' => 1234.56), " +
                "'cargoDescription' (chaîne décrivant le type de fret ou de transport, ex: 'Semi-remorque', 'Palettes', null si inconnu), " +
                "'notes' (chaîne avec toutes autres informations utiles comme le nom des chauffeurs ou commentaires, null si rien). " +
                "IMPORTANT pour le champ 'revenue': recopie l'intégralité du montant visible sur le document, chiffre par chiffre, avant de le convertir.";

            JsonNode jsonResult = AnthropicOcrSupport.callAnthropicVision(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    image.getBytes(), mimeType, false, prompt);

            log.info("Anthropic raw response (Mission): {}", jsonResult);

            LocalDateTime plannedDeparture = getLocalDateTimeNodeFromField(jsonResult, "plannedDeparture");
            if (plannedDeparture != null && plannedDeparture.getYear() < currentYear) {
                plannedDeparture = plannedDeparture.withYear(currentYear);
            }

            LocalDateTime plannedReturn = getLocalDateTimeNodeFromField(jsonResult, "plannedReturn");
            if (plannedReturn != null && plannedReturn.getYear() < currentYear) {
                plannedReturn = plannedReturn.withYear(currentYear);
            }

            return com.transport.tms.dto.fleet.response.OcrMissionResult.builder()
                    .title(AnthropicOcrSupport.getTextNode(jsonResult, "title"))
                    .departureLocation(AnthropicOcrSupport.getTextNode(jsonResult, "departureLocation"))
                    .arrivalLocation(AnthropicOcrSupport.getTextNode(jsonResult, "arrivalLocation"))
                    .plannedDeparture(plannedDeparture)
                    .plannedReturn(plannedReturn)
                    .revenue(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "revenue"))
                    .cargoDescription(AnthropicOcrSupport.getTextNode(jsonResult, "cargoDescription"))
                    .notes(AnthropicOcrSupport.getTextNode(jsonResult, "notes"))
                    .build();

        } catch (Exception e) {
            log.error("Erreur lors de l'extraction OCR via Anthropic (Mission)", e);
            throw new InvalidOperationException("Erreur lors de l'analyse du document de mission: " + e.getMessage());
        }
    }

    private LocalDateTime getLocalDateTimeNodeFromField(JsonNode node, String fieldName) {
        String raw = AnthropicOcrSupport.getTextNode(node, fieldName);
        if (raw == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(raw, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (Exception e1) {
            LocalDate d = AnthropicOcrSupport.parseDateString(raw);
            if (d != null) {
                return d.atStartOfDay();
            }
            log.warn("Impossible de parser la date/heure '{}', champ ignoré.", raw);
            return null;
        }
    }

    @Override
    public com.transport.tms.dto.fleet.response.OcrDocumentResult extractDocumentData(MultipartFile image) {
        validateImageAndKey(image);

        try {
            String mimeType = resolveMimeType(image, true);
            boolean isPdf = "application/pdf".equalsIgnoreCase(mimeType);
            String prompt =
                "Analyse ce document administratif (carte grise, assurance, permis de conduire, visite technique, etc.). " +
                "Extrais toutes les informations disponibles et renvoie UNIQUEMENT un objet JSON valide, sans markdown, avec exactement ces clés : " +
                "'typeDocument' (chaîne: INSURANCE, TECHNICAL_CONTROL, REGISTRATION, PERMIT, CONTRACT, PAYSLIP, ou OTHER selon ce qui est détecté), " +
                "'referenceNumber' (chaîne, ex: numéro de permis, numéro de série, numéro de police d'assurance), " +
                "'issueDate' (chaîne au format YYYY-MM-DD, date de délivrance ou d'émission, format source DD/MM/YYYY), " +
                "'expiryDate' (chaîne au format YYYY-MM-DD, date de fin de validité ou d'expiration, format source DD/MM/YYYY), " +
                "'issuer' (chaîne, organisme émetteur, ex: Préfecture, nom de l'assurance), " +
                "'amount' (nombre décimal avec point comme séparateur, ex: coût de la carte grise ou de l'assurance, ou null si non applicable), " +
                "'notes' (chaîne, toutes autres informations pertinentes, null si rien).";

            JsonNode jsonResult = AnthropicOcrSupport.extractWithAutoOrientation(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    image.getBytes(), mimeType, isPdf, prompt).json;

            log.info("Anthropic parsed reply (Document Flotte): {}", jsonResult);

            return objectMapper.treeToValue(jsonResult, com.transport.tms.dto.fleet.response.OcrDocumentResult.class);

        } catch (InvalidOperationException e) {
            throw e;
        } catch (org.springframework.web.client.HttpClientErrorException e) {
            log.error("Anthropic HTTP error {}: {}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new InvalidOperationException("Erreur API IA (" + e.getStatusCode() + "): " + e.getResponseBodyAsString());
        } catch (Exception e) {
            log.error("Erreur inattendue lors de l'extraction du document: {}", e.getMessage(), e);
            throw new InvalidOperationException("Erreur de traitement : " + e.getMessage());
        }
    }

    @Override
    public com.transport.tms.dto.fleet.response.OcrExpenseResult extractExpenseData(MultipartFile image) {
        validateImageAndKey(image);

        try {
            String mimeType = resolveMimeType(image, true);
            boolean isPdf = "application/pdf".equalsIgnoreCase(mimeType);
            int currentYear = LocalDate.now().getYear();
            String prompt =
                "Extrais les données de ce justificatif de dépense. Renvoie UNIQUEMENT un objet JSON valide, sans markdown ni commentaires, avec exactement ces clés :\n" +
                AnthropicOcrSupport.ORIENTATION_FIELD_INSTRUCTION +
                "- 'amountTTC' : nombre décimal avec point (le montant total payé)\n" +
                "- 'receiptNumber' : chaîne (le numéro de facture ou de reçu, null si absent)\n" +
                "- 'rawDate' : recopie CARACTÈRE PAR CARACTÈRE la date EXACTE imprimée sur le ticket (ex: '12/11/" + currentYear + "', null si absente)\n" +
                "- 'dateDepense' : chaîne format YYYY-MM-DD (format source européen DD/MM/YYYY ; lis l'année chiffre par chiffre)\n" +
                "- 'timeDepense' : chaîne format HH:mm ('00:00' si absente)\n" +
                "- 'categorie' : chaîne parmi HEBERGEMENT, REPAS, TELEPHONE, EQUIPEMENT, STATIONNEMENT, REPARATION_URGENTE, AUTRE\n" +
                "- 'notes' : chaîne décrivant rapidement le reçu (ex: nom du commerçant).";

            AnthropicOcrSupport.ExtractionResult extraction = AnthropicOcrSupport.extractWithAutoOrientation(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    image.getBytes(), mimeType, isPdf, prompt);
            JsonNode jsonResult = extraction.json;

            AnthropicOcrSupport.DateResolution dateRes = AnthropicOcrSupport.resolveAndVerifyDate(
                    restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                    extraction.uprightImageBytes,
                    AnthropicOcrSupport.getTextNode(jsonResult, "rawDate"),
                    AnthropicOcrSupport.getTextNode(jsonResult, "dateDepense"),
                    AnthropicOcrSupport.getTextNode(jsonResult, "timeDepense"),
                    "HIGH", null
            );
            LocalDateTime dateDepense = (dateRes.date != null)
                    ? LocalDateTime.of(dateRes.date, dateRes.time)
                    : null;

            return com.transport.tms.dto.fleet.response.OcrExpenseResult.builder()
                    .amountTTC(AnthropicOcrSupport.getBigDecimalNode(jsonResult, "amountTTC"))
                    .receiptNumber(AnthropicOcrSupport.getTextNode(jsonResult, "receiptNumber"))
                    .dateDepense(dateDepense)
                    .categorie(AnthropicOcrSupport.getTextNode(jsonResult, "categorie"))
                    .notes(AnthropicOcrSupport.getTextNode(jsonResult, "notes"))
                    .build();

        } catch (Exception e) {
            log.error("Erreur lors de l'extraction OCR via Anthropic pour dépense", e);
            throw new InvalidOperationException("Erreur lors de l'analyse du reçu: " + e.getMessage());
        }
    }

    private void validateImageAndKey(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new InvalidOperationException("L'image fournie est vide ou nulle.");
        }
        if (anthropicApiKey == null || anthropicApiKey.isEmpty()) {
            throw new InvalidOperationException("La clé API Anthropic n'est pas configurée.");
        }
    }

    private String resolveMimeType(MultipartFile file, boolean allowPdf) {
        String mimeType = file.getContentType();
        if (mimeType == null) {
            return "image/jpeg";
        }
        if (allowPdf && "application/pdf".equalsIgnoreCase(mimeType)) {
            return "application/pdf";
        }
        return mimeType.startsWith("image/") ? mimeType : "image/jpeg";
    }
}