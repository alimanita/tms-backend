package com.transport.tms.service.fleet.fleetImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.transport.tms.dto.fleet.request.BatchTicketSaveItem;
import com.transport.tms.dto.fleet.request.BatchTicketSaveRequest;
import com.transport.tms.dto.fleet.request.PeageRequest;
import com.transport.tms.dto.fleet.request.PleinCarburantRequest;
import com.transport.tms.dto.fleet.response.BatchTicketItemResult;
import com.transport.tms.dto.fleet.response.BatchTicketSaveResult;
import com.transport.tms.dto.fleet.response.PeageResponse;
import com.transport.tms.dto.fleet.response.PleinCarburantResponse;
import com.transport.tms.exception.InvalidOperationException;
import com.transport.tms.service.fleet.BatchTicketOcrService;
import com.transport.tms.service.fleet.PeageService;
import com.transport.tms.service.fleet.PleinCarburantService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class BatchTicketOcrServiceImpl implements BatchTicketOcrService {

    @Value("${anthropic.api-key:${tms.anthropic.api-key:}}")
    private String anthropicApiKey;

    @Value("${tms.anthropic.model:claude-haiku-4-5-20251001}")
    private String anthropicModel;

    private final PeageService peageService;
    private final PleinCarburantService pleinCarburantService;

    private final RestTemplate restTemplate = new RestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public List<BatchTicketItemResult> analyzeBatch(List<MultipartFile> files) {
        if (files == null || files.isEmpty()) {
            throw new InvalidOperationException("Aucun fichier fourni pour le traitement en masse.");
        }
        if (files.size() > 20) {
            throw new InvalidOperationException("Vous ne pouvez pas traiter plus de 20 tickets simultanément.");
        }
        if (anthropicApiKey == null || anthropicApiKey.trim().isEmpty()) {
            throw new InvalidOperationException("La clé API Anthropic n'est pas configurée.");
        }

        List<BatchTicketItemResult> results = new ArrayList<>();

        for (int i = 0; i < files.size(); i++) {
            MultipartFile file = files.get(i);
            try {
                BatchTicketItemResult item = analyzeSingleTicket(file, i + 1);
                results.add(item);
            } catch (Exception e) {
                log.error("Erreur lors de l'analyse du ticket batch index {}", i + 1, e);
                results.add(BatchTicketItemResult.builder()
                        .ticketIndex(i + 1)
                        .fileName(file.getOriginalFilename())
                        .ticketType("UNKNOWN")
                        .typeConfidence("UNKNOWN")
                        .processingStatus("ERROR")
                        .errorMessage("Échec de l'analyse IA: " + e.getMessage())
                        .dateConfidence("NONE")
                        .build());
            }
        }

        return results;
    }

    private BatchTicketItemResult analyzeSingleTicket(MultipartFile file, int index) throws Exception {
        String mimeType = file.getContentType();
        boolean isPdf = "application/pdf".equalsIgnoreCase(mimeType);
        if (mimeType == null || (!mimeType.startsWith("image/") && !isPdf)) {
            mimeType = "image/jpeg";
        }

        int currentYear = LocalDate.now().getYear();
        String prompt = "Analyse ce document (ticket de péage, de carburant ou autre) et renvoie UNIQUEMENT un objet JSON valide, sans markdown, avec exactement ces clés :\n" +
                AnthropicOcrSupport.ORIENTATION_FIELD_INSTRUCTION +
                "- 'documentType' : 'PEAGE' si c'est un ticket de péage/autoroute (mentions: gare, péage, autoroute, ASF, VINCI, COFIROUTE, SANEF, APRR, ADM, Toll Collect, Einbuchungsbeleg, PEDAGGIO, ATTESTATO DI TRANSITO, USCITA, ENTRATA, AUTOSTRADE, TELEPASS, ITP, PEAJE, etc.), " +
                "'CARBURANT' si c'est un ticket de carburant/essence (mentions: litres, liters, litri, diesel, essence, station, gazole, gasoil, gasolio, pompe, SP95, SP98, AdBlue, TotalEnergies, Shell, BP, Eni, Q8, etc.), 'UNKNOWN' sinon.\n" +
                "- 'typeConfidence' : 'HIGH' si tu es certain du type (indices clairs), 'LOW' si tu as un doute.\n" +
                "- 'rawDate' : recopie CARACTÈRE PAR CARACTÈRE la date EXACTE de la transaction/paiement telle qu'imprimée sur le ticket (ex: '11/12/2026', '07/12/2026', '12.11.26'), SANS la reformater ni inverser jour/mois. Si aucune date n'est lisible, mets null.\n" +
                "- 'operationDate' : la date de la transaction/opération convertie au format YYYY-MM-DD. RÈGLES STRICTES SUR LA DATE :\n" +
                "  1) Lis l'année exacte imprimée chiffre par chiffre (ne devine jamais l'année et distingue bien '6', '5', '4', '8'). Si un numéro de ticket/transaction commence par YYYYMMDD (ex: 20261207...), vérifie la cohérence avec la date imprimée. N'utilise l'année en cours " + currentYear + " QUE si l'année est totalement absente du ticket.\n" +
                "  2) FORMAT EUROPÉEN STRICT (DD/MM/YYYY) : le premier nombre est TOUJOURS le JOUR, le second est le MOIS, le troisième est l'ANNÉE (ex: '11/12/" + currentYear + "' = 11 décembre " + currentYear + " => '" + currentYear + "-12-11', et '12/11/" + currentYear + "' = 12 novembre " + currentYear + " => '" + currentYear + "-11-12').\n" +
                "  3) En cas de ticket d'autoroute avec Entrée (ENTRATA) et Sortie (USCITA), retiens la date de SORTIE / PAIEMENT ('USCITA', 'DATA e ORA', 'Date:'). Ignore 'Non Rilevabile' et les dates de validité/expiration de carte bancaire.\n" +
                "  4) Si aucune date n'est présente, mets null.\n" +
                "- 'operationTime' : l'heure de la transaction au format HH:mm. Si absente, mets '00:00'.\n" +
                "- 'dateConfidence' : 'HIGH' si la date de transaction est claire et certaine, 'LOW' si plusieurs dates ambiguës ou chiffres flous, 'NONE' si aucune date détectée.\n" +
                "- 'dateWarning' : message explicatif en français si dateConfidence est LOW ou NONE, null sinon.\n" +
                "- 'amountTTC' : montant TTC total payé (nombre décimal avec point, ex: 8.90 ou 3.40), null si non trouvé.\n" +
                "- 'amountHT' : montant HT (nombre), null si non trouvé.\n" +
                "- 'tvaRate' : taux TVA en % (nombre, ex: 20.0), null si non trouvé.\n" +
                "- 'tvaAmount' : montant TVA (nombre), null si non trouvé.\n" +
                "- 'gareEntree' : gare d'entrée / ENTRATA (chaîne, ignore 'Non Rilevabile'), null si non trouvé (uniquement pour PEAGE).\n" +
                "- 'gareSortie' : gare de sortie / USCITA (chaîne), null si non trouvé (uniquement pour PEAGE).\n" +
                "- 'receiptNumber' : le numéro UNIQUE d'identification du ticket. RÈGLES STRICTES :\n" +
                "  1) Cherche sous les libellés : 'N° de ticket', 'N. de ticket', 'N. de transac.', 'N° transaction', 'TICKET A CONSERVER' (numéro juste en dessous), 'Tr:', 'Ticket No', 'Ticket Nr', 'Bon n°', 'Reçu n°', 'FCx', 'Code hash', 'N° facture', 'Einbuchungsnummer', 'Booking ref', 'N° passage', ou le numéro de code-barres si aucun autre numéro de reçu n'est présent.\n" +
                "  2) Lis chaque caractère UN PAR UN de gauche à droite SANS sauter ni doubler aucun caractère.\n" +
                "  3) Si aucun numéro n'est visible, mets null.\n" +
                "- 'operatorName' : société opérateur (ex: ASF, VINCI, COFIROUTE, ITP S.p.A., Autostrade, TotalEnergies, Shell, CAMPSA, ADM, Afriquia, Toll Collect, etc.), null si non trouvé.\n" +
                "- 'quantityLiters' : quantité de carburant en litres (nombre), null si non trouvé (uniquement pour CARBURANT).\n" +
                "- 'pricePerLiter' : prix par litre (nombre), null si non trouvé (uniquement pour CARBURANT).\n" +
                "- 'fuelType' : type de carburant ('DIESEL', 'ESSENCE', 'GPL', 'ELECTRIQUE'), null si non trouvé (uniquement pour CARBURANT).";

        AnthropicOcrSupport.ExtractionResult extraction = AnthropicOcrSupport.extractWithAutoOrientation(
                restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                file.getBytes(), mimeType, isPdf, prompt);
        JsonNode json = extraction.json;

        String docType = Optional.ofNullable(AnthropicOcrSupport.getTextNode(json, "documentType"))
                .orElse("UNKNOWN").toUpperCase();
        String typeConfidence = Optional.ofNullable(AnthropicOcrSupport.getTextNode(json, "typeConfidence"))
                .orElse("LOW").toUpperCase();

        AnthropicOcrSupport.DateResolution dateRes = AnthropicOcrSupport.resolveAndVerifyDate(
                restTemplate, objectMapper, anthropicApiKey, anthropicModel,
                extraction.uprightImageBytes,
                AnthropicOcrSupport.getTextNode(json, "rawDate"),
                AnthropicOcrSupport.getTextNode(json, "operationDate"),
                AnthropicOcrSupport.getTextNode(json, "operationTime"),
                AnthropicOcrSupport.getTextNode(json, "dateConfidence"),
                AnthropicOcrSupport.getTextNode(json, "dateWarning")
        );

        String dateConfidence = dateRes.confidence;
        String dateWarning = dateRes.warning;
        String isoDateTimeStr = (dateRes.date != null)
                ? LocalDateTime.of(dateRes.date, dateRes.time).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                : null;

        BigDecimal amountTTC = AnthropicOcrSupport.getBigDecimalNode(json, "amountTTC");
        BigDecimal amountHT = AnthropicOcrSupport.getBigDecimalNode(json, "amountHT");
        BigDecimal tvaAmount = AnthropicOcrSupport.getBigDecimalNode(json, "tvaAmount");
        BigDecimal tvaRate = AnthropicOcrSupport.getBigDecimalNode(json, "tvaRate");

        // Compute status
        String processingStatus = "OK";
        if ("UNKNOWN".equals(docType)) {
            processingStatus = "ERROR";
        } else if ("LOW".equals(typeConfidence) || "LOW".equals(dateConfidence) || "NONE".equals(dateConfidence) || amountTTC == null) {
            processingStatus = "PARTIAL";
        }

        return BatchTicketItemResult.builder()
                .ticketIndex(index)
                .fileName(file.getOriginalFilename())
                .ticketType(docType)
                .typeConfidence(typeConfidence)
                .processingStatus(processingStatus)
                .operationDate(isoDateTimeStr)
                .dateConfidence(dateConfidence)
                .dateWarning(dateWarning)
                .amountTTC(amountTTC)
                .amountHT(amountHT)
                .tvaAmount(tvaAmount)
                .tvaRate(tvaRate)
                .gareEntree(AnthropicOcrSupport.getTextNode(json, "gareEntree"))
                .gareSortie(AnthropicOcrSupport.getTextNode(json, "gareSortie"))
                .receiptNumber(AnthropicOcrSupport.getTextNode(json, "receiptNumber"))
                .societeAutoroute(AnthropicOcrSupport.getTextNode(json, "operatorName"))
                .quantityLiters(AnthropicOcrSupport.getBigDecimalNode(json, "quantityLiters"))
                .totalCost(amountTTC != null ? amountTTC : AnthropicOcrSupport.getBigDecimalNode(json, "totalCost"))
                .pricePerLiter(AnthropicOcrSupport.getBigDecimalNode(json, "pricePerLiter"))
                .fuelType(AnthropicOcrSupport.getTextNode(json, "fuelType"))
                .build();
    }

    @Override
    public BatchTicketSaveResult saveBatch(BatchTicketSaveRequest request, Map<Integer, MultipartFile> proofFiles) {
        if (request == null || request.getItems() == null || request.getItems().isEmpty()) {
            throw new InvalidOperationException("Aucun élément à enregistrer.");
        }

        List<BatchTicketSaveResult.BatchTicketSaveItemResult> results = new ArrayList<>();
        int savedCount = 0;
        int failedCount = 0;

        for (BatchTicketSaveItem item : request.getItems()) {
            try {
                if (item.getVehiculeId() == null) {
                    throw new InvalidOperationException("Le véhicule est obligatoire pour le ticket #" + item.getTicketIndex());
                }

                LocalDateTime opDate = LocalDateTime.now();
                if (item.getOperationDate() != null && !item.getOperationDate().isEmpty()) {
                    try {
                        opDate = LocalDateTime.parse(item.getOperationDate());
                    } catch (Exception e) {
                        try {
                            opDate = LocalDate.parse(item.getOperationDate()).atStartOfDay();
                        } catch (Exception ignored) {}
                    }
                }

                String receiptNum = (item.getReceiptNumber() != null && !item.getReceiptNumber().isBlank() && !"null".equalsIgnoreCase(item.getReceiptNumber()))
                        ? item.getReceiptNumber().trim() : null;

                // Récupère le fichier justificatif pour ce ticket (indexé par ticketIndex)
                MultipartFile proofFile = (proofFiles != null) ? proofFiles.get(item.getTicketIndex()) : null;

                if ("PEAGE".equalsIgnoreCase(item.getTicketType())) {
                    BigDecimal ttc = item.getAmountTTC() != null && item.getAmountTTC().compareTo(BigDecimal.ZERO) > 0 
                            ? item.getAmountTTC() : BigDecimal.valueOf(0.01);

                    PeageRequest pr = new PeageRequest(
                            item.getVehiculeId(),
                            item.getChauffeurId(),
                            item.getMissionId(),
                            opDate,
                            item.getAmountHT(),
                            item.getTvaRate(),
                            item.getTvaAmount(),
                            ttc,
                            item.getGareEntree(),
                            item.getGareSortie(),
                            receiptNum,
                            item.getSocieteAutoroute(),
                            item.getNotes()
                    );
                    PeageResponse response = peageService.create(pr, proofFile);
                    results.add(BatchTicketSaveResult.BatchTicketSaveItemResult.builder()
                            .ticketIndex(item.getTicketIndex())
                            .ticketType("PEAGE")
                            .savedId(response.id())
                            .success(true)
                            .build());
                    savedCount++;

                } else if ("CARBURANT".equalsIgnoreCase(item.getTicketType())) {
                    BigDecimal qty = (item.getQuantityLiters() != null && item.getQuantityLiters().compareTo(BigDecimal.ZERO) > 0)
                            ? item.getQuantityLiters() : BigDecimal.ONE;
                    BigDecimal total = (item.getAmountTTC() != null && item.getAmountTTC().compareTo(BigDecimal.ZERO) > 0)
                            ? item.getAmountTTC() 
                            : ((item.getTotalCost() != null && item.getTotalCost().compareTo(BigDecimal.ZERO) > 0) ? item.getTotalCost() : BigDecimal.valueOf(0.01));
                    BigDecimal pricePerL = item.getPricePerLiter();
                    if (pricePerL == null && qty.compareTo(BigDecimal.ZERO) > 0 && total.compareTo(BigDecimal.ZERO) > 0) {
                        pricePerL = total.divide(qty, 3, RoundingMode.HALF_UP);
                    }
                    if (pricePerL == null || pricePerL.compareTo(BigDecimal.ZERO) <= 0) {
                        pricePerL = BigDecimal.ONE;
                    }

                    String fuelType = item.getFuelType() != null && !item.getFuelType().isEmpty() ? item.getFuelType() : "DIESEL";

                    PleinCarburantRequest pcr = new PleinCarburantRequest(
                            item.getVehiculeId(),
                            item.getChauffeurId(),
                            item.getMissionId(),
                            opDate,
                            fuelType,
                            qty,
                            pricePerL,
                            null, null, true,
                            receiptNum,
                            item.getNotes(),
                            item.getAmountHT(),
                            total,
                            item.getTvaRate(),
                            item.getTvaAmount(),
                            false, null, null
                    );

                    PleinCarburantResponse response = pleinCarburantService.create(pcr, proofFile);
                    results.add(BatchTicketSaveResult.BatchTicketSaveItemResult.builder()
                            .ticketIndex(item.getTicketIndex())
                            .ticketType("CARBURANT")
                            .savedId(response.id())
                            .success(true)
                            .build());
                    savedCount++;
                } else {
                    throw new InvalidOperationException("Type de ticket invalide ou inconnu pour le ticket #" + item.getTicketIndex());
                }

            } catch (Exception e) {
                log.error("Erreur enregistrement ticket batch #{}: {}", item.getTicketIndex(), e.getMessage());
                results.add(BatchTicketSaveResult.BatchTicketSaveItemResult.builder()
                        .ticketIndex(item.getTicketIndex())
                        .ticketType(item.getTicketType())
                        .savedId(null)
                        .success(false)
                        .errorMessage(e.getMessage())
                        .build());
                failedCount++;
            }
        }

        return BatchTicketSaveResult.builder()
                .savedCount(savedCount)
                .failedCount(failedCount)
                .results(results)
                .build();
    }
}
