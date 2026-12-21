package com.transport.tms.service.fleet.fleetImpl;

import com.transport.tms.domain.entity.fleet.Mission;
import com.transport.tms.domain.entity.fleet.ParametresConsommation;
import com.transport.tms.domain.entity.fleet.PleinCarburant;
import com.transport.tms.domain.entity.fleet.ReleveConsommation;
import com.transport.tms.domain.entity.fleet.Vehicule;
import com.transport.tms.dto.fleet.rapport.ClassementCamionsConsommationDto;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseRequest;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseResponse;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseResponse.AlerteConsommationDto;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseResponse.PeriodeHistoriqueDto;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseResponse.TicketConsommationDto;
import com.transport.tms.dto.fleet.rapport.ParametresConsommationDto;
import com.transport.tms.exception.InvalidOperationException;
import com.transport.tms.repository.fleet.MissionRepository;
import com.transport.tms.repository.fleet.ParametresConsommationRepository;
import com.transport.tms.repository.fleet.PleinCarburantRepository;
import com.transport.tms.repository.fleet.ReleveConsommationRepository;
import com.transport.tms.repository.fleet.VehiculeRepository;
import com.transport.tms.service.fleet.ConsommationAnalyseService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional
public class ConsommationAnalyseServiceImpl implements ConsommationAnalyseService {

    private static final BigDecimal CENT = BigDecimal.valueOf(100);
    private static final BigDecimal DEFAULT_SEUIL_HIST = new BigDecimal("10.00");
    private static final BigDecimal DEFAULT_SEUIL_CAT = new BigDecimal("15.00");
    private static final int DEFAULT_DUREE_COURTE_JOURS = 7;
    private static final int MAX_PERIODES_HISTORIQUES = 3;

    private final VehiculeRepository vehiculeRepository;
    private final PleinCarburantRepository pleinCarburantRepository;
    private final MissionRepository missionRepository;
    private final ParametresConsommationRepository parametresRepository;
    private final ReleveConsommationRepository releveRepository;

    @Override
    public ConsommationAnalyseResponse analyser(ConsommationAnalyseRequest request) {
        validerRequete(request);

        Vehicule vehicule = vehiculeRepository.findById(request.getVehiculeId())
                .orElseThrow(() -> new EntityNotFoundException("Véhicule introuvable avec l'ID = " + request.getVehiculeId()));

        ParametresConsommationDto seuils = getParametres();
        LocalDate dateDebut = request.getDateDebut();
        LocalDate dateFin = request.getDateFin();
        long dureeJours = ChronoUnit.DAYS.between(dateDebut, dateFin) + 1;
        BigDecimal kmReels = request.getCompteurFin().subtract(request.getCompteurDebut()).setScale(2, RoundingMode.HALF_UP);

        LocalDateTime debutDt = dateDebut.atStartOfDay();
        LocalDateTime finDt = dateFin.atTime(23, 59, 59);

        List<PleinCarburant> allTickets = pleinCarburantRepository
                .findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(vehicule.getId(), debutDt, finDt);
        List<Mission> missions = missionRepository
                .findByVehiculeOverlapPeriod(vehicule.getId(), debutDt, finDt);

        PeriodMetrics metrics = computePeriodMetrics(vehicule, kmReels, debutDt, allTickets, missions);

        // Optionnel : sauvegarder ce relevé pour enrichir l'historique futur
        if (Boolean.TRUE.equals(request.getSauvegarderReleve()) && kmReels.compareTo(BigDecimal.ZERO) > 0) {
            releveRepository.save(ReleveConsommation.builder()
                    .vehicule(vehicule)
                    .dateDebut(dateDebut)
                    .dateFin(dateFin)
                    .compteurDebut(request.getCompteurDebut())
                    .compteurFin(request.getCompteurFin())
                    .litresConsommes(metrics.litresCarburant)
                    .consoL100(metrics.consoL100)
                    .fiabilite(metrics.fiabilite)
                    .build());
        }

        // Comparaison 1 : historique du même camion
        HistoriqueResult histResult = computeHistoriqueCamion(vehicule, dateDebut, dureeJours, metrics.consoL100);

        // Comparaison 2 : moyenne des autres camions de même catégorie sur la même période
        CategorieResult catResult = computeMoyenneCategorie(vehicule, dateDebut, dateFin, metrics.consoL100);

        // Alertes & statut global
        boolean periodeCourte = dureeJours <= seuils.getDureeCourteMaxJours();
        boolean alertesSuspendues = "INDICATIF".equals(metrics.fiabilite) && periodeCourte;

        List<String> donneesIncalculables = new ArrayList<>();
        if (metrics.consoL100 == null) {
            donneesIncalculables.add("Consommation L/100 km incalculable (km réels = 0 ou aucun ticket carburant hors AdBlue sur la période).");
        }
        if ("INCALCULABLE".equals(metrics.kmPrevusStatut)) {
            donneesIncalculables.add("Km prévus des missions incalculables (aucune mission de la période ne renseigne les km prévus).");
        }
        if (Boolean.TRUE.equals(seuils.getVerifierCapaciteReservoir())
                && (vehicule.getCapaciteReservoir() == null || vehicule.getCapaciteReservoir().compareTo(BigDecimal.ZERO) <= 0)) {
            donneesIncalculables.add("Contrôle capacité réservoir incalculable (capacité réservoir du véhicule non renseignée).");
        }
        if ("INCALCULABLE".equals(histResult.statut)) {
            donneesIncalculables.add("Comparaison historique incalculable (aucune période précédente exploitable pour ce camion).");
        }
        if ("INCALCULABLE".equals(catResult.statut)) {
            donneesIncalculables.add(catResult.raisonIncalculable != null
                    ? catResult.raisonIncalculable
                    : "Comparaison catégorie incalculable.");
        }

        List<AlerteConsommationDto> alertes = evaluateAlertes(
                vehicule, metrics, histResult, catResult, seuils, alertesSuspendues);

        StatutGlobal global = resolveStatutGlobal(metrics.consoL100, metrics.fiabilite, alertes);

        return ConsommationAnalyseResponse.builder()
                .vehiculeId(vehicule.getId())
                .vehiculeReference(vehicule.getReference())
                .immatriculation(vehicule.getImmatriculation())
                .marque(vehicule.getMarque())
                .modele(vehicule.getModele())
                .categorie(vehicule.getCategorie() != null ? vehicule.getCategorie().name() : null)
                .capaciteReservoir(vehicule.getCapaciteReservoir())
                .dateDebut(dateDebut)
                .dateFin(dateFin)
                .dureeJours(dureeJours)
                .compteurDebut(request.getCompteurDebut())
                .compteurFin(request.getCompteurFin())
                .kmReels(kmReels)
                .litresCarburant(metrics.litresCarburant)
                .coutTotal(metrics.coutTotal)
                .consoL100(metrics.consoL100)
                .nbTicketsCarburant(metrics.nbTicketsCarburant)
                .nbTicketsExclusAdBlue(metrics.nbTicketsExclusAdBlue)
                .litresAdBlueExclus(metrics.litresAdBlueExclus)
                .nbMissions(missions.size())
                .nbMissionsAvecKmPrevus(metrics.nbMissionsAvecKmPrevus)
                .kmPrevusMissions(metrics.kmPrevusMissions)
                .ecartKm(metrics.ecartKm)
                .ecartKmPct(metrics.ecartKmPct)
                .kmPrevusStatut(metrics.kmPrevusStatut)
                .fiabilite(metrics.fiabilite)
                .fiabiliteRaison(metrics.fiabiliteRaison)
                .debutPleinComplet(metrics.debutPleinComplet)
                .finPleinComplet(metrics.finPleinComplet)
                .periodeCourte(periodeCourte)
                .alertesSuspenduesPeriodeCourte(alertesSuspendues)
                .moyenneHistoriqueL100(histResult.moyenneL100)
                .ecartHistoriquePct(histResult.ecartPct)
                .historiqueStatut(histResult.statut)
                .periodesPrecedentes(histResult.periodes)
                .moyenneCategorieL100(catResult.moyenneL100)
                .ecartCategoriePct(catResult.ecartPct)
                .nbCamionsCategorieCompares(catResult.nbCamionsCompares)
                .categorieStatut(catResult.statut)
                .statutGlobal(global.code)
                .statutLibelle(global.libelle)
                .alertes(alertes)
                .donneesIncalculables(donneesIncalculables)
                .tickets(metrics.ticketsDtos)
                .seuilsAppliques(seuils)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public ClassementCamionsConsommationDto getClassement(
            LocalDate dateDebut,
            LocalDate dateFin,
            List<ConsommationAnalyseRequest> saisiesManuelles) {

        if (dateDebut == null || dateFin == null) {
            throw new InvalidOperationException("Les dates de début et de fin sont obligatoires.");
        }
        if (dateFin.isBefore(dateDebut)) {
            throw new InvalidOperationException("La date de fin ne peut pas être antérieure à la date de début.");
        }

        ParametresConsommationDto seuils = getParametres();
        long dureeJours = ChronoUnit.DAYS.between(dateDebut, dateFin) + 1;
        boolean periodeCourte = dureeJours <= seuils.getDureeCourteMaxJours();

        LocalDateTime debutDt = dateDebut.atStartOfDay();
        LocalDateTime finDt = dateFin.atTime(23, 59, 59);

        Map<Long, ConsommationAnalyseRequest> overrides = new HashMap<>();
        if (saisiesManuelles != null) {
            for (ConsommationAnalyseRequest req : saisiesManuelles) {
                if (req.getVehiculeId() != null) {
                    validerRequete(req);
                    overrides.put(req.getVehiculeId(), req);
                }
            }
        }

        List<Vehicule> vehicules = vehiculeRepository.findByActifTrueOrderByImmatriculationAsc();
        Map<Long, List<PleinCarburant>> ticketsByVehicle = pleinCarburantRepository
                .findByFillingDateBetweenOrderByFillingDateAsc(debutDt, finDt)
                .stream()
                .collect(Collectors.groupingBy(p -> p.getVehicule().getId()));

        Map<Long, List<Mission>> missionsByVehicle = missionRepository
                .findAllWithVehiculeOverlapPeriod(debutDt, finDt)
                .stream()
                .filter(m -> m.getVehicule() != null)
                .collect(Collectors.groupingBy(m -> m.getVehicule().getId()));

        List<ClassementCamionsConsommationDto.LigneCamionConsommationDto> lignes = new ArrayList<>();
        Map<Long, PeriodMetrics> metricsByVehicle = new HashMap<>();

        // 1ère passe : calculer km / litres / L/100km pour chaque véhicule
        for (Vehicule v : vehicules) {
            List<PleinCarburant> vTickets = ticketsByVehicle.getOrDefault(v.getId(), List.of());
            List<Mission> vMissions = missionsByVehicle.getOrDefault(v.getId(), List.of());

            KmResolution kmRes = resolveKmForVehicle(v, dateDebut, dateFin, overrides.get(v.getId()), vTickets, vMissions);
            PeriodMetrics metrics = computePeriodMetrics(v, kmRes.km, debutDt, vTickets, vMissions);
            metricsByVehicle.put(v.getId(), metrics);

            ClassementCamionsConsommationDto.LigneCamionConsommationDto ligne =
                    ClassementCamionsConsommationDto.LigneCamionConsommationDto.builder()
                            .vehiculeId(v.getId())
                            .reference(v.getReference())
                            .immatriculation(v.getImmatriculation())
                            .marque(v.getMarque())
                            .modele(v.getModele())
                            .categorie(v.getCategorie() != null ? v.getCategorie().name() : null)
                            .capaciteReservoir(v.getCapaciteReservoir())
                            .kmReels(kmRes.km)
                            .litresCarburant(metrics.litresCarburant)
                            .coutTotal(metrics.coutTotal)
                            .consoL100(metrics.consoL100)
                            .kmPrevusMissions(metrics.kmPrevusMissions)
                            .ecartKm(metrics.ecartKm)
                            .fiabilite(metrics.fiabilite)
                            .sourceKm(kmRes.source)
                            .build();
            lignes.add(ligne);
        }

        // 2ème passe : moyennes par catégorie & alertes
        Map<String, List<Map.Entry<Long, BigDecimal>>> consosByCategory = new HashMap<>();
        for (var l : lignes) {
            if (l.getCategorie() != null && l.getConsoL100() != null) {
                consosByCategory
                        .computeIfAbsent(l.getCategorie(), k -> new ArrayList<>())
                        .add(Map.entry(l.getVehiculeId(), l.getConsoL100()));
            }
        }

        for (int i = 0; i < vehicules.size(); i++) {
            Vehicule v = vehicules.get(i);
            var l = lignes.get(i);
            PeriodMetrics metrics = metricsByVehicle.get(v.getId());

            List<BigDecimal> peerConsos = consosByCategory.getOrDefault(l.getCategorie(), List.of()).stream()
                    .filter(e -> !e.getKey().equals(v.getId()))
                    .map(Map.Entry::getValue)
                    .toList();

            CategorieResult catRes = computeCategoryFromPeerValues(v, l.getConsoL100(), peerConsos);
            l.setMoyenneCategorieL100(catRes.moyenneL100);
            l.setEcartCategoriePct(catRes.ecartPct);

            boolean alertesSuspendues = "INDICATIF".equals(metrics.fiabilite) && periodeCourte;
            HistoriqueResult histRes = computeHistoriqueCamion(v, dateDebut, dureeJours, metrics.consoL100);
            List<AlerteConsommationDto> alertes = evaluateAlertes(v, metrics, histRes, catRes, seuils, alertesSuspendues);

            l.setAlertesMessages(alertes.stream().map(AlerteConsommationDto::getMessage).toList());
            StatutGlobal global = resolveStatutGlobal(metrics.consoL100, metrics.fiabilite, alertes);
            l.setStatutGlobal(global.code);
            l.setStatutLibelle(global.libelle);
        }

        // Tri par L/100 km croissant (incalculables en dernier)
        lignes.sort(Comparator
                .comparing(ClassementCamionsConsommationDto.LigneCamionConsommationDto::getConsoL100,
                        Comparator.nullsLast(BigDecimal::compareTo))
                .thenComparing(ClassementCamionsConsommationDto.LigneCamionConsommationDto::getImmatriculation,
                        Comparator.nullsLast(String::compareToIgnoreCase)));

        int rang = 1;
        for (var l : lignes) {
            if (l.getConsoL100() != null) {
                l.setRang(rang++);
            }
        }

        return ClassementCamionsConsommationDto.builder()
                .dateDebut(dateDebut)
                .dateFin(dateFin)
                .dureeJours(dureeJours)
                .seuilsAppliques(seuils)
                .camions(lignes)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public ParametresConsommationDto getParametres() {
        ParametresConsommation entity = parametresRepository.findFirstByIdEntrepriseIsNullOrderByIdAsc()
                .orElseGet(this::defaultEntity);
        return toDto(entity);
    }

    @Override
    public ParametresConsommationDto updateParametres(ParametresConsommationDto dto) {
        ParametresConsommation entity = parametresRepository.findFirstByIdEntrepriseIsNullOrderByIdAsc()
                .orElseGet(this::defaultEntity);
        entity.setSeuilEcartHistoriquePct(dto.getSeuilEcartHistoriquePct());
        entity.setSeuilEcartCategoriePct(dto.getSeuilEcartCategoriePct());
        entity.setDureeCourteMaxJours(dto.getDureeCourteMaxJours());
        entity.setVerifierCapaciteReservoir(dto.getVerifierCapaciteReservoir());
        return toDto(parametresRepository.save(entity));
    }

    // ── Logique de calcul pure ────────────────────────────────────────────────

    private void validerRequete(ConsommationAnalyseRequest request) {
        if (request == null) {
            throw new InvalidOperationException("La requête d'analyse est obligatoire.");
        }
        if (request.getDateDebut() == null || request.getDateFin() == null) {
            throw new InvalidOperationException("Les dates de début et de fin sont obligatoires.");
        }
        if (request.getDateFin().isBefore(request.getDateDebut())) {
            throw new InvalidOperationException("La date de fin ne peut pas être antérieure à la date de début.");
        }
        if (request.getCompteurDebut() == null || request.getCompteurFin() == null) {
            throw new InvalidOperationException("Les compteurs de début et de fin sont obligatoires.");
        }
        if (request.getCompteurDebut().compareTo(BigDecimal.ZERO) < 0
                || request.getCompteurFin().compareTo(BigDecimal.ZERO) < 0) {
            throw new InvalidOperationException("Les compteurs doivent être positifs.");
        }
        if (request.getCompteurFin().compareTo(request.getCompteurDebut()) < 0) {
            throw new InvalidOperationException(
                    "Le compteur de fin (" + request.getCompteurFin()
                    + ") ne peut pas être inférieur au compteur de début (" + request.getCompteurDebut() + ").");
        }
    }

    private PeriodMetrics computePeriodMetrics(
            Vehicule vehicule,
            BigDecimal kmReels,
            LocalDateTime debutDt,
            List<PleinCarburant> allTickets,
            List<Mission> missions) {

        PeriodMetrics m = new PeriodMetrics();
        BigDecimal capacite = vehicule.getCapaciteReservoir();

        List<PleinCarburant> nonAdBlue = new ArrayList<>();
        for (PleinCarburant p : allTickets) {
            boolean adBlue = isAdBlue(p);
            BigDecimal qty = p.getQuantityLiters() != null ? p.getQuantityLiters() : BigDecimal.ZERO;
            BigDecimal amount = p.getTotalAmount() != null ? p.getTotalAmount() : BigDecimal.ZERO;
            boolean depasse = !adBlue && capacite != null
                    && capacite.compareTo(BigDecimal.ZERO) > 0
                    && qty.compareTo(capacite) > 0;

            if (adBlue) {
                m.nbTicketsExclusAdBlue++;
                m.litresAdBlueExclus = m.litresAdBlueExclus.add(qty);
            } else {
                nonAdBlue.add(p);
                m.nbTicketsCarburant++;
                m.litresCarburant = m.litresCarburant.add(qty);
                m.coutTotal = m.coutTotal.add(amount);
                if (depasse) {
                    m.ticketsDepassantReservoir.add(p);
                }
            }

            m.ticketsDtos.add(TicketConsommationDto.builder()
                    .id(p.getId())
                    .reference(p.getReference())
                    .fillingDate(p.getFillingDate())
                    .fuelType(p.getFuelType())
                    .quantityLiters(qty)
                    .pricePerLiter(p.getPricePerLiter())
                    .montantTotal(amount)
                    .isFullTank(p.getIsFullTank())
                    .mileageBefore(p.getMileageBefore())
                    .mileageAfter(p.getMileageAfter())
                    .excluAdBlue(adBlue)
                    .depasseReservoir(depasse)
                    .build());
        }

        m.litresCarburant = m.litresCarburant.setScale(3, RoundingMode.HALF_UP);
        m.coutTotal = m.coutTotal.setScale(2, RoundingMode.HALF_UP);
        m.litresAdBlueExclus = m.litresAdBlueExclus.setScale(3, RoundingMode.HALF_UP);

        if (kmReels != null && kmReels.compareTo(BigDecimal.ZERO) > 0
                && m.nbTicketsCarburant > 0
                && m.litresCarburant.compareTo(BigDecimal.ZERO) > 0) {
            m.consoL100 = m.litresCarburant.multiply(CENT).divide(kmReels, 2, RoundingMode.HALF_UP);
        } else {
            m.consoL100 = null;
        }

        // Missions : km prévus & écart
        BigDecimal totalKmPrevus = BigDecimal.ZERO;
        int withPlanned = 0;
        for (Mission mission : missions) {
            if (mission.getDistancePrevueKm() != null) {
                totalKmPrevus = totalKmPrevus.add(mission.getDistancePrevueKm());
                withPlanned++;
            }
        }
        m.nbMissionsAvecKmPrevus = withPlanned;
        if (missions.isEmpty()) {
            m.kmPrevusStatut = "AUCUNE_MISSION";
        } else if (withPlanned == 0) {
            m.kmPrevusStatut = "INCALCULABLE";
        } else {
            m.kmPrevusMissions = totalKmPrevus.setScale(2, RoundingMode.HALF_UP);
            m.kmPrevusStatut = (withPlanned == missions.size()) ? "COMPLET" : "PARTIEL";
            if (kmReels != null) {
                m.ecartKm = kmReels.subtract(m.kmPrevusMissions).setScale(2, RoundingMode.HALF_UP);
                if (m.kmPrevusMissions.compareTo(BigDecimal.ZERO) > 0) {
                    m.ecartKmPct = m.ecartKm.multiply(CENT).divide(m.kmPrevusMissions, 2, RoundingMode.HALF_UP);
                }
            }
        }

        // Fiabilité : plein complet au départ -> plein complet à l'arrivée
        evaluateFiabilite(vehicule.getId(), debutDt, nonAdBlue, m);

        return m;
    }

    private void evaluateFiabilite(
            Long vehiculeId,
            LocalDateTime debutDt,
            List<PleinCarburant> nonAdBlueInPeriod,
            PeriodMetrics m) {

        if (m.consoL100 == null) {
            m.fiabilite = "INCALCULABLE";
            m.fiabiliteRaison = "Consommation incalculable faute de kilométrage positif ou de ticket carburant hors AdBlue.";
            return;
        }

        // Rechercher le dernier plein non-AdBlue avant le début de la période
        Optional<PleinCarburant> beforeOpt = pleinCarburantRepository
                .findTopByVehiculeIdAndFillingDateLessThanEqualOrderByFillingDateDesc(vehiculeId, debutDt.minusNanos(1));
        PleinCarburant before = beforeOpt.filter(p -> !isAdBlue(p)).orElse(null);

        PleinCarburant firstInPeriod = nonAdBlueInPeriod.get(0);
        PleinCarburant lastInPeriod = nonAdBlueInPeriod.get(nonAdBlueInPeriod.size() - 1);

        boolean debutComplet;
        if (before != null) {
            debutComplet = Boolean.TRUE.equals(before.getIsFullTank());
        } else {
            // Aucun plein antérieur : la période commence par un plein complet s'il y a au moins 2 pleins dont le 1er est complet
            debutComplet = nonAdBlueInPeriod.size() >= 2 && Boolean.TRUE.equals(firstInPeriod.getIsFullTank());
        }

        boolean finComplet = Boolean.TRUE.equals(lastInPeriod.getIsFullTank());

        m.debutPleinComplet = debutComplet;
        m.finPleinComplet = finComplet;

        if (debutComplet && finComplet) {
            m.fiabilite = "FIABLE";
            m.fiabiliteRaison = "La période va d'un plein complet à un plein complet.";
        } else {
            m.fiabilite = "INDICATIF";
            if (!debutComplet && !finComplet) {
                m.fiabiliteRaison = "Ni le plein de départ ni le dernier plein de la période ne sont des pleins complets.";
            } else if (!debutComplet) {
                m.fiabiliteRaison = "La période ne démarre pas après un plein complet de référence.";
            } else {
                m.fiabiliteRaison = "Le dernier plein de la période n'est pas un plein complet.";
            }
        }
    }

    private HistoriqueResult computeHistoriqueCamion(
            Vehicule vehicule,
            LocalDate dateDebut,
            long dureeJours,
            BigDecimal consoActuelle) {

        HistoriqueResult res = new HistoriqueResult();
        List<PeriodeHistoriqueDto> periodes = new ArrayList<>();
        Set<LocalDate> coveredStarts = new HashSet<>();

        // 1. Relevés enregistrés antérieurs
        List<ReleveConsommation> saved = releveRepository
                .findByVehiculeIdAndDateFinBeforeOrderByDateFinDesc(vehicule.getId(), dateDebut);
        for (ReleveConsommation r : saved) {
            if (periodes.size() >= MAX_PERIODES_HISTORIQUES) break;
            if (r.getConsoL100() != null) {
                coveredStarts.add(r.getDateDebut());
                periodes.add(PeriodeHistoriqueDto.builder()
                        .libelle("Relevé " + r.getDateDebut() + " → " + r.getDateFin())
                        .dateDebut(r.getDateDebut())
                        .dateFin(r.getDateFin())
                        .kmReels(r.getCompteurFin().subtract(r.getCompteurDebut()))
                        .litres(r.getLitresConsommes())
                        .consoL100(r.getConsoL100())
                        .fiabilite(r.getFiabilite())
                        .source("RELEVE_SAISI")
                        .build());
            }
        }

        // 2. Compléter jusqu'à 3 tranches précédentes de même durée via tickets/missions
        for (int step = 1; step <= MAX_PERIODES_HISTORIQUES && periodes.size() < MAX_PERIODES_HISTORIQUES; step++) {
            LocalDate pFin = dateDebut.minusDays((step - 1L) * dureeJours + 1L);
            LocalDate pDebut = pFin.minusDays(dureeJours - 1L);
            if (coveredStarts.contains(pDebut)) continue;

            LocalDateTime pDebutDt = pDebut.atStartOfDay();
            LocalDateTime pFinDt = pFin.atTime(23, 59, 59);
            List<PleinCarburant> pTickets = pleinCarburantRepository
                    .findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(vehicule.getId(), pDebutDt, pFinDt);
            List<Mission> pMissions = missionRepository
                    .findByVehiculeOverlapPeriod(vehicule.getId(), pDebutDt, pFinDt);

            KmResolution kmRes = resolveKmFromTicketsOrMissions(pTickets, pMissions);
            if (kmRes.km != null && kmRes.km.compareTo(BigDecimal.ZERO) > 0) {
                PeriodMetrics pm = computePeriodMetrics(vehicule, kmRes.km, pDebutDt, pTickets, pMissions);
                if (pm.consoL100 != null) {
                    periodes.add(PeriodeHistoriqueDto.builder()
                            .libelle("Période -" + step + " (" + pDebut + " → " + pFin + ")")
                            .dateDebut(pDebut)
                            .dateFin(pFin)
                            .kmReels(kmRes.km)
                            .litres(pm.litresCarburant)
                            .cout(pm.coutTotal)
                            .consoL100(pm.consoL100)
                            .fiabilite(pm.fiabilite)
                            .source("TICKETS_MISSIONS")
                            .build());
                }
            }
        }

        res.periodes = periodes;
        if (periodes.isEmpty()) {
            res.statut = "INCALCULABLE";
            return res;
        }

        BigDecimal sum = periodes.stream()
                .map(PeriodeHistoriqueDto::getConsoL100)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        res.moyenneL100 = sum.divide(BigDecimal.valueOf(periodes.size()), 2, RoundingMode.HALF_UP);
        res.statut = "CALCULABLE";

        if (consoActuelle != null && res.moyenneL100.compareTo(BigDecimal.ZERO) > 0) {
            res.ecartPct = consoActuelle.subtract(res.moyenneL100)
                    .multiply(CENT)
                    .divide(res.moyenneL100, 2, RoundingMode.HALF_UP);
        }
        return res;
    }

    private CategorieResult computeMoyenneCategorie(
            Vehicule vehicule,
            LocalDate dateDebut,
            LocalDate dateFin,
            BigDecimal consoActuelle) {

        CategorieResult res = new CategorieResult();
        if (vehicule.getCategorie() == null) {
            res.statut = "INCALCULABLE";
            res.raisonIncalculable = "Comparaison catégorie incalculable (catégorie du camion non renseignée).";
            return res;
        }

        LocalDateTime debutDt = dateDebut.atStartOfDay();
        LocalDateTime finDt = dateFin.atTime(23, 59, 59);

        List<Vehicule> peers = vehiculeRepository.findByActifTrueOrderByImmatriculationAsc().stream()
                .filter(v -> !v.getId().equals(vehicule.getId()) && vehicule.getCategorie().equals(v.getCategorie()))
                .toList();

        if (peers.isEmpty()) {
            res.statut = "INCALCULABLE";
            res.raisonIncalculable = "Comparaison catégorie incalculable (aucun autre camion actif dans la catégorie "
                    + vehicule.getCategorie().name() + ").";
            return res;
        }

        List<BigDecimal> peerConsos = new ArrayList<>();
        for (Vehicule peer : peers) {
            List<PleinCarburant> pTickets = pleinCarburantRepository
                    .findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(peer.getId(), debutDt, finDt);
            List<Mission> pMissions = missionRepository
                    .findByVehiculeOverlapPeriod(peer.getId(), debutDt, finDt);

            KmResolution kmRes = resolveKmForVehicle(peer, dateDebut, dateFin, null, pTickets, pMissions);
            if (kmRes.km != null && kmRes.km.compareTo(BigDecimal.ZERO) > 0) {
                PeriodMetrics pm = computePeriodMetrics(peer, kmRes.km, debutDt, pTickets, pMissions);
                if (pm.consoL100 != null) {
                    peerConsos.add(pm.consoL100);
                }
            }
        }

        return computeCategoryFromPeerValues(vehicule, consoActuelle, peerConsos);
    }

    private CategorieResult computeCategoryFromPeerValues(
            Vehicule vehicule,
            BigDecimal consoActuelle,
            List<BigDecimal> peersOnly) {

        CategorieResult res = new CategorieResult();
        if (vehicule.getCategorie() == null) {
            res.statut = "INCALCULABLE";
            res.raisonIncalculable = "Comparaison catégorie incalculable (catégorie non renseignée).";
            return res;
        }
        if (peersOnly == null || peersOnly.isEmpty()) {
            res.statut = "INCALCULABLE";
            res.raisonIncalculable = "Comparaison catégorie incalculable (aucun autre camion de la catégorie "
                    + vehicule.getCategorie().name() + " n'a une consommation calculable sur cette période).";
            return res;
        }

        BigDecimal sum = peersOnly.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        res.moyenneL100 = sum.divide(BigDecimal.valueOf(peersOnly.size()), 2, RoundingMode.HALF_UP);
        res.nbCamionsCompares = peersOnly.size();
        res.statut = "CALCULABLE";

        if (consoActuelle != null && res.moyenneL100.compareTo(BigDecimal.ZERO) > 0) {
            res.ecartPct = consoActuelle.subtract(res.moyenneL100)
                    .multiply(CENT)
                    .divide(res.moyenneL100, 2, RoundingMode.HALF_UP);
        }
        return res;
    }

    private List<AlerteConsommationDto> evaluateAlertes(
            Vehicule vehicule,
            PeriodMetrics metrics,
            HistoriqueResult histResult,
            CategorieResult catResult,
            ParametresConsommationDto seuils,
            boolean alertesSuspenduesPeriodeCourte) {

        List<AlerteConsommationDto> alertes = new ArrayList<>();

        // 1. Dépassement capacité réservoir sur un ticket individuel (toujours vérifié si capacité connue)
        if (Boolean.TRUE.equals(seuils.getVerifierCapaciteReservoir())
                && vehicule.getCapaciteReservoir() != null
                && vehicule.getCapaciteReservoir().compareTo(BigDecimal.ZERO) > 0) {
            for (PleinCarburant t : metrics.ticketsDepassantReservoir) {
                alertes.add(AlerteConsommationDto.builder()
                        .code("DEPASSEMENT_RESERVOIR")
                        .libelle("anomalie à vérifier")
                        .message("Ticket " + t.getReference() + " (" + t.getQuantityLiters()
                                + " L) supérieur à la capacité du réservoir (" + vehicule.getCapaciteReservoir() + " L).")
                        .valeurConstatee(t.getQuantityLiters())
                        .seuilReference(vehicule.getCapaciteReservoir())
                        .build());
            }
        }

        // 2 & 3. Surconsommations vs historique (+10%) et vs catégorie (+15%) — désactivées sur période courte indicative
        if (!alertesSuspenduesPeriodeCourte && metrics.consoL100 != null) {
            if (histResult.ecartPct != null && histResult.ecartPct.compareTo(seuils.getSeuilEcartHistoriquePct()) > 0) {
                alertes.add(AlerteConsommationDto.builder()
                        .code("ECART_HISTORIQUE")
                        .libelle("anomalie à vérifier")
                        .message("Consommation supérieure de +" + histResult.ecartPct
                                + " % à l'historique du camion (seuil : +" + seuils.getSeuilEcartHistoriquePct() + " %).")
                        .valeurConstatee(histResult.ecartPct)
                        .seuilReference(seuils.getSeuilEcartHistoriquePct())
                        .build());
            }

            if (catResult.ecartPct != null && catResult.ecartPct.compareTo(seuils.getSeuilEcartCategoriePct()) > 0) {
                alertes.add(AlerteConsommationDto.builder()
                        .code("ECART_CATEGORIE")
                        .libelle("anomalie à vérifier")
                        .message("Consommation supérieure de +" + catResult.ecartPct
                                + " % à la moyenne de la catégorie "
                                + (vehicule.getCategorie() != null ? vehicule.getCategorie().name() : "")
                                + " (seuil : +" + seuils.getSeuilEcartCategoriePct() + " %).")
                        .valeurConstatee(catResult.ecartPct)
                        .seuilReference(seuils.getSeuilEcartCategoriePct())
                        .build());
            }
        }

        return alertes;
    }

    private StatutGlobal resolveStatutGlobal(
            BigDecimal consoL100,
            String fiabilite,
            List<AlerteConsommationDto> alertes) {

        if (!alertes.isEmpty()) {
            return new StatutGlobal("ANOMALIE_A_VERIFIER", "anomalie à vérifier");
        }
        if (consoL100 == null) {
            return new StatutGlobal("INCALCULABLE", "incalculable");
        }
        if ("INDICATIF".equals(fiabilite)) {
            return new StatutGlobal("INDICATIF", "indicatif");
        }
        return new StatutGlobal("NORMAL", "normal");
    }

    private KmResolution resolveKmForVehicle(
            Vehicule vehicule,
            LocalDate dateDebut,
            LocalDate dateFin,
            ConsommationAnalyseRequest override,
            List<PleinCarburant> tickets,
            List<Mission> missions) {

        if (override != null && override.getCompteurDebut() != null && override.getCompteurFin() != null) {
            return new KmResolution(override.getCompteurFin().subtract(override.getCompteurDebut()), "SAISI");
        }

        // Chercher un relevé sauvegardé couvrant exactement cette période
        Optional<ReleveConsommation> exactReleve = releveRepository
                .findByVehiculeIdOrderByDateFinDesc(vehicule.getId())
                .stream()
                .filter(r -> dateDebut.equals(r.getDateDebut()) && dateFin.equals(r.getDateFin()))
                .findFirst();
        if (exactReleve.isPresent()) {
            ReleveConsommation r = exactReleve.get();
            return new KmResolution(r.getCompteurFin().subtract(r.getCompteurDebut()), "RELEVE");
        }

        return resolveKmFromTicketsOrMissions(tickets, missions);
    }

    private KmResolution resolveKmFromTicketsOrMissions(List<PleinCarburant> tickets, List<Mission> missions) {
        BigDecimal minBefore = null;
        BigDecimal maxAfter = null;
        BigDecimal minAfter = null;
        BigDecimal sumDistanceSinceLast = BigDecimal.ZERO;

        for (PleinCarburant p : tickets) {
            if (isAdBlue(p)) continue;
            if (p.getMileageBefore() != null) {
                minBefore = (minBefore == null || p.getMileageBefore().compareTo(minBefore) < 0)
                        ? p.getMileageBefore() : minBefore;
            }
            if (p.getMileageAfter() != null) {
                maxAfter = (maxAfter == null || p.getMileageAfter().compareTo(maxAfter) > 0)
                        ? p.getMileageAfter() : maxAfter;
                minAfter = (minAfter == null || p.getMileageAfter().compareTo(minAfter) < 0)
                        ? p.getMileageAfter() : minAfter;
            }
            if (p.getDistanceSinceLast() != null && p.getDistanceSinceLast().compareTo(BigDecimal.ZERO) > 0) {
                sumDistanceSinceLast = sumDistanceSinceLast.add(p.getDistanceSinceLast());
            }
        }

        if (minBefore != null && maxAfter != null && maxAfter.compareTo(minBefore) > 0) {
            return new KmResolution(maxAfter.subtract(minBefore), "TICKETS");
        }
        if (minAfter != null && maxAfter != null && maxAfter.compareTo(minAfter) > 0) {
            return new KmResolution(maxAfter.subtract(minAfter), "TICKETS");
        }
        if (sumDistanceSinceLast.compareTo(BigDecimal.ZERO) > 0) {
            return new KmResolution(sumDistanceSinceLast, "TICKETS");
        }

        BigDecimal missionsKm = BigDecimal.ZERO;
        for (Mission m : missions) {
            BigDecimal km = m.getTotalKm();
            if (km != null && km.compareTo(BigDecimal.ZERO) > 0) {
                missionsKm = missionsKm.add(km);
            }
        }
        if (missionsKm.compareTo(BigDecimal.ZERO) > 0) {
            return new KmResolution(missionsKm, "MISSIONS");
        }

        return new KmResolution(null, "INDISPONIBLE");
    }

    static boolean isAdBlue(PleinCarburant p) {
        if (p == null || p.getFuelType() == null) {
            return false;
        }
        String normalized = p.getFuelType().replaceAll("[\\s_-]+", "").toUpperCase(Locale.ROOT);
        return "ADBLUE".equals(normalized);
    }

    private ParametresConsommation defaultEntity() {
        return ParametresConsommation.builder()
                .seuilEcartHistoriquePct(DEFAULT_SEUIL_HIST)
                .seuilEcartCategoriePct(DEFAULT_SEUIL_CAT)
                .dureeCourteMaxJours(DEFAULT_DUREE_COURTE_JOURS)
                .verifierCapaciteReservoir(true)
                .build();
    }

    private ParametresConsommationDto toDto(ParametresConsommation entity) {
        return ParametresConsommationDto.builder()
                .seuilEcartHistoriquePct(entity.getSeuilEcartHistoriquePct())
                .seuilEcartCategoriePct(entity.getSeuilEcartCategoriePct())
                .dureeCourteMaxJours(entity.getDureeCourteMaxJours())
                .verifierCapaciteReservoir(entity.getVerifierCapaciteReservoir())
                .build();
    }

    private static class PeriodMetrics {
        BigDecimal litresCarburant = BigDecimal.ZERO;
        BigDecimal coutTotal = BigDecimal.ZERO;
        BigDecimal consoL100;
        int nbTicketsCarburant = 0;
        int nbTicketsExclusAdBlue = 0;
        BigDecimal litresAdBlueExclus = BigDecimal.ZERO;

        int nbMissionsAvecKmPrevus = 0;
        BigDecimal kmPrevusMissions;
        BigDecimal ecartKm;
        BigDecimal ecartKmPct;
        String kmPrevusStatut = "AUCUNE_MISSION";

        String fiabilite = "INCALCULABLE";
        String fiabiliteRaison;
        boolean debutPleinComplet;
        boolean finPleinComplet;

        List<PleinCarburant> ticketsDepassantReservoir = new ArrayList<>();
        List<TicketConsommationDto> ticketsDtos = new ArrayList<>();
    }

    private static class HistoriqueResult {
        BigDecimal moyenneL100;
        BigDecimal ecartPct;
        String statut = "INCALCULABLE";
        List<PeriodeHistoriqueDto> periodes = new ArrayList<>();
    }

    private static class CategorieResult {
        BigDecimal moyenneL100;
        BigDecimal ecartPct;
        int nbCamionsCompares = 0;
        String statut = "INCALCULABLE";
        String raisonIncalculable;
    }

    private record KmResolution(BigDecimal km, String source) {}
    private record StatutGlobal(String code, String libelle) {}
}
