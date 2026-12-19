package com.transport.tms.service.fleet.fleetImpl;

import com.transport.tms.domain.entity.Utilisateur;
import com.transport.tms.domain.entity.fleet.Chauffeur;
import com.transport.tms.domain.entity.fleet.DepenseMission;
import com.transport.tms.domain.entity.fleet.Mission;
import com.transport.tms.domain.entity.fleet.PleinCarburant;
import com.transport.tms.domain.entity.fleet.SocietePartenaire;
import com.transport.tms.domain.entity.fleet.Vehicule;
import com.transport.tms.domain.enums.StatutChauffeur;
import com.transport.tms.domain.enums.StatutVehicule;
import com.transport.tms.dto.fleet.request.DepenseMissionRequest;
import com.transport.tms.dto.fleet.request.MissionRequest;
import com.transport.tms.dto.fleet.response.DepenseMissionResponse;
import com.transport.tms.dto.fleet.response.MissionResponse;
import com.transport.tms.dto.fleet.response.MissionSummaryResponse;
import com.transport.tms.exception.InvalidOperationException;
import com.transport.tms.mapper.fleet.MissionMapper;
import com.transport.tms.repository.fleet.ChauffeurRepository;
import com.transport.tms.repository.fleet.DepenseMissionRepository;
import com.transport.tms.repository.fleet.MissionRepository;
import com.transport.tms.repository.fleet.PleinCarburantRepository;
import com.transport.tms.repository.fleet.SocietePartenaireRepository;
import com.transport.tms.repository.fleet.VehiculeRepository;
import com.transport.tms.security.UserPrincipal;
import com.transport.tms.service.fleet.FileStorageService;
import com.transport.tms.service.fleet.MissionService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.transport.tms.repository.fleet.PeageRepository;

@Service
@Slf4j
@Transactional
@RequiredArgsConstructor
public class MissionServiceImpl implements MissionService {

    private final MissionRepository missionRepository;
    private final VehiculeRepository vehiculeRepository;
    private final ChauffeurRepository chauffeurRepository;
    private final DepenseMissionRepository depenseMissionRepository;
    private final PleinCarburantRepository pleinCarburantRepository;
    private final PeageRepository peageRepository;
    private final SocietePartenaireRepository partenaireRepository;
    private final FileStorageService fileStorageService;
    private final MissionMapper mapper;
    private final com.transport.tms.repository.fleet.DepenseDiverseRepository depenseDiverseRepository;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private static final int MAX_TENTATIVES_REFERENCE = 5;

    private static final Set<String> ROLES_GESTION = Set.of(
            "ROLE_SUPER_ADMIN", "ROLE_ADMIN", "ROLE_MANAGER", "ROLE_VENDEUR"
    );

    private boolean estGestion(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(String::toUpperCase)
                .anyMatch(ROLES_GESTION::contains);
    }

    private UserPrincipal utilisateurConnecte(Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal up) {
            return up;
        }
        throw new AccessDeniedException("Utilisateur non authentifié");
    }
    @Override
    public MissionResponse create(MissionRequest request, org.springframework.web.multipart.MultipartFile letter) {
        return create(request, letter, null);
    }

    @Override
    public MissionResponse create(MissionRequest request, org.springframework.web.multipart.MultipartFile letter, org.springframework.web.multipart.MultipartFile cmr) {
        if (missionRepository.existsByTitle(request.title())) {
            throw new InvalidOperationException("Une mission avec ce titre existe déjà");
        }

        Mission mission = mapper.toEntity(request);
        mission.setReference(genererReferenceUnique());
        mission.setStatut(Mission.StatutMission.PLANNED);

        applyExecutionModeRules(mission, request);

        if (letter != null && !letter.isEmpty()) {
            String filePath = fileStorageService.store(letter);
            mission.setLetterMissionPath(filePath);
        }

        if (cmr != null && !cmr.isEmpty()) {
            String filePath = fileStorageService.store(cmr);
            mission.setCmrPath(filePath);
        }

        return mapper.toResponse(missionRepository.save(mission));
    }

    @Override
    public MissionResponse update(Long id, MissionRequest request, org.springframework.web.multipart.MultipartFile letter) {
        return update(id, request, letter, null);
    }

    @Override
    public MissionResponse update(Long id, MissionRequest request, org.springframework.web.multipart.MultipartFile letter, org.springframework.web.multipart.MultipartFile cmr) {
        Mission mission = findEntityById(id);
        if (mission.getStatut() != Mission.StatutMission.PLANNED) {
            throw new InvalidOperationException("Une mission ne peut être modifiée qu'en statut PLANNED");
        }
        if (missionRepository.existsByTitleAndIdNot(request.title(), id)) {
            throw new InvalidOperationException("Une mission avec ce titre existe déjà");
        }

        mapper.updateEntity(mission, request);

        // Retain reference and status
        mission.setReference(mission.getReference());
        // mission.setStatut(Mission.StatutMission.PLANNED);

        applyExecutionModeRules(mission, request);

        if (letter != null && !letter.isEmpty()) {
            String filePath = fileStorageService.store(letter);
            mission.setLetterMissionPath(filePath);
        }

        if (cmr != null && !cmr.isEmpty()) {
            String filePath = fileStorageService.store(cmr);
            mission.setCmrPath(filePath);
        }

        return mapper.toResponse(missionRepository.save(mission));
    }

    @Override
    public MissionResponse uploadLetter(Long id, org.springframework.web.multipart.MultipartFile file) {
        Mission mission = findEntityById(id);
        if (mission.getStatut() != Mission.StatutMission.PLANNED && mission.getStatut() != Mission.StatutMission.IN_PROGRESS) {
            throw new InvalidOperationException("La lettre de mission ne peut être ajoutée qu'en statut PLANNED ou IN_PROGRESS");
        }
        if (file != null && !file.isEmpty()) {
            String filePath = fileStorageService.store(file);
            mission.setLetterMissionPath(filePath);
        }
        return mapper.toResponse(missionRepository.save(mission));
    }

    @Override
    public MissionResponse uploadCmr(Long id, org.springframework.web.multipart.MultipartFile file) {
        Mission mission = findEntityById(id);
        if (file != null && !file.isEmpty()) {
            String filePath = fileStorageService.store(file);
            mission.setCmrPath(filePath);
        }
        return mapper.toResponse(missionRepository.save(mission));
    }

    private void applyExecutionModeRules(Mission mission, MissionRequest request) {
        String modeStr = request.modeExecution() != null ? request.modeExecution() : "INTERNAL";
        com.transport.tms.domain.enums.ModeExecution mode = com.transport.tms.domain.enums.ModeExecution.valueOf(modeStr);
        mission.setModeExecution(mode);

        if (mode == com.transport.tms.domain.enums.ModeExecution.SUBCONTRACTED) {
            mission.setVehicule(null);
            if (mission.getChauffeurSlots() != null) {
                mission.getChauffeurSlots().clear();
            }

            if (request.partenaireId() == null) {
                throw new InvalidOperationException("Un partenaire est requis pour une mission sous-traitée");
            }
            SocietePartenaire partenaire = partenaireRepository.findById(request.partenaireId())
                    .orElseThrow(() -> new EntityNotFoundException("Partenaire introuvable"));
            mission.setPartenaire(partenaire);
            mission.setExterneCamion(request.externeCamion());
            mission.setExterneChauffeur(request.externeChauffeur());

            if (mission.getStatutSousTraitance() == null) {
                mission.setStatutSousTraitance(com.transport.tms.domain.enums.StatutSousTraitance.PROPOSED);
            }

            java.math.BigDecimal taux = request.tauxCommission();
            if (taux == null && partenaire.getTauxCommissionDefaut() != null) {
                taux = partenaire.getTauxCommissionDefaut();
            }
            // Taux par défaut 10% si non renseigné
            if (taux == null) taux = new java.math.BigDecimal("10");
            mission.setTauxCommission(taux);

            if (mission.getRevenue() != null) {
                // SUBCONTRACTED : votre bénéfice = revenue × taux%
                java.math.BigDecimal montantComm = mission.getRevenue().multiply(taux).divide(new java.math.BigDecimal("100"), 2, java.math.RoundingMode.HALF_UP);
                mission.setMontantCommission(montantComm);
                mission.setMontantReversePartenaire(mission.getRevenue().subtract(montantComm));
            } else {
                mission.setMontantCommission(null);
                mission.setMontantReversePartenaire(null);
            }

        } else if (mode == com.transport.tms.domain.enums.ModeExecution.PARTNER_MISSION) {
            // Le partenaire vous confie une mission, vous lui payez un %
            if (request.partenaireId() == null) {
                throw new InvalidOperationException("Un partenaire est requis pour ce type de mission");
            }
            SocietePartenaire partenaire = partenaireRepository.findById(request.partenaireId())
                    .orElseThrow(() -> new EntityNotFoundException("Partenaire introuvable"));
            mission.setPartenaire(partenaire);
            mission.setExterneCamion(request.externeCamion());
            mission.setExterneChauffeur(request.externeChauffeur());
            if (mission.getStatutSousTraitance() == null) {
                mission.setStatutSousTraitance(com.transport.tms.domain.enums.StatutSousTraitance.PROPOSED);
            }

            java.math.BigDecimal taux = request.tauxCommission();
            if (taux == null && partenaire.getTauxCommissionDefaut() != null) {
                taux = partenaire.getTauxCommissionDefaut();
            }
            if (taux == null) taux = new java.math.BigDecimal("10");
            mission.setTauxCommission(taux);

            if (mission.getRevenue() != null) {
                // PARTNER_MISSION : vous payez au partenaire = revenue × taux%
                // Votre bénéfice = revenue × (100% - taux%)
                java.math.BigDecimal montantPartenaire = mission.getRevenue().multiply(taux).divide(new java.math.BigDecimal("100"), 2, java.math.RoundingMode.HALF_UP);
                java.math.BigDecimal votreBenefice = mission.getRevenue().subtract(montantPartenaire);
                mission.setMontantReversePartenaire(montantPartenaire); // ce que vous payez au partenaire
                mission.setMontantCommission(votreBenefice);            // votre bénéfice
            } else {
                mission.setMontantCommission(null);
                mission.setMontantReversePartenaire(null);
            }

            // Véhicule et chauffeurs optionnels (mission confiée par le partenaire, vous gérez avec vos propres moyens)
            if (request.vehiculeId() != null) {
                Vehicule vehicule = findVehiculeById(request.vehiculeId());
                mission.setVehicule(vehicule);
            }
            if (mission.getChauffeurSlots() == null) mission.setChauffeurSlots(new ArrayList<>());
            mission.getChauffeurSlots().clear();
            if (request.chauffeurs() != null) {
                for (com.transport.tms.dto.fleet.request.ChauffeurSlotRequest slotReq : request.chauffeurs()) {
                    Chauffeur c = findChauffeurById(slotReq.chauffeurId());
                    com.transport.tms.domain.entity.fleet.MissionChauffeurSlot slot = new com.transport.tms.domain.entity.fleet.MissionChauffeurSlot();
                    slot.setMission(mission);
                    slot.setChauffeur(c);
                    slot.setHeureDebut(parseSlotDateTime(slotReq.heureDebut()));
                    slot.setHeureFin(parseSlotDateTime(slotReq.heureFin()));
                    mission.getChauffeurSlots().add(slot);
                }
            }

        } else {
            // Mode INTERNAL
            mission.setPartenaire(null);
            mission.setTauxCommission(null);
            mission.setMontantCommission(null);
            mission.setMontantReversePartenaire(null);
            mission.setExterneCamion(null);
            mission.setExterneChauffeur(null);
            mission.setStatutSousTraitance(null);

            if (request.vehiculeId() != null) {
                Vehicule vehicule = findVehiculeById(request.vehiculeId());
                // La disponibilité n'est vérifiée qu'au démarrage, pas à la planification
                if (vehicule.getStatut() != StatutVehicule.DISPONIBLE) {
                    log.warn("Planification avec véhicule non disponible ({}): statut={}", vehicule.getReference(), vehicule.getStatut());
                }
                mission.setVehicule(vehicule);
            } else {
                mission.setVehicule(null);
            }

            if (mission.getChauffeurSlots() == null) {
                mission.setChauffeurSlots(new ArrayList<>());
            }
            mission.getChauffeurSlots().clear();

            if (request.chauffeurs() != null) {
                for (com.transport.tms.dto.fleet.request.ChauffeurSlotRequest slotReq : request.chauffeurs()) {
                    Chauffeur c = findChauffeurById(slotReq.chauffeurId());
                    validerPermisVehicule(c);
                    // Avertissement si chauffeur non disponible (ne bloque pas la planification)
                    if (c.getStatut() != StatutChauffeur.DISPONIBLE) {
                        log.warn("Planification avec chauffeur non disponible ({} {}): statut={}", c.getNom(), c.getPrenom(), c.getStatut());
                    }
                    com.transport.tms.domain.entity.fleet.MissionChauffeurSlot slot = new com.transport.tms.domain.entity.fleet.MissionChauffeurSlot();
                    slot.setMission(mission);
                    slot.setChauffeur(c);
                    slot.setHeureDebut(parseSlotDateTime(slotReq.heureDebut()));
                    slot.setHeureFin(parseSlotDateTime(slotReq.heureFin()));
                    mission.getChauffeurSlots().add(slot);
                }
            }
            if (mission.getChauffeurSlots().isEmpty()) {
                throw new InvalidOperationException("Au moins un chauffeur est requis pour une mission interne");
            }
        }
    }

    @Override
    public org.springframework.core.io.Resource getLetterMission(Long id) {
        Mission mission = findEntityById(id);
        if (mission.getLetterMissionPath() == null || mission.getLetterMissionPath().isBlank()) {
            throw new EntityNotFoundException("Aucune lettre de mission attachée à cette mission");
        }
        return fileStorageService.load(mission.getLetterMissionPath());
    }

    @Override
    public org.springframework.core.io.Resource getCmr(Long id) {
        Mission mission = findEntityById(id);
        if (mission.getCmrPath() == null || mission.getCmrPath().isBlank()) {
            throw new EntityNotFoundException("Aucun document CMR attaché à cette mission");
        }
        return fileStorageService.load(mission.getCmrPath());
    }

    @Override
    @Transactional(readOnly = true)
    public MissionResponse findById(Long id) {
        return mapper.toResponse(findEntityById(id));
    }

    private List<jakarta.persistence.criteria.Predicate> buildMissionPredicates(
            jakarta.persistence.criteria.Root<Mission> root,
            jakarta.persistence.criteria.CriteriaQuery<?> query,
            jakarta.persistence.criteria.CriteriaBuilder cb,
            Mission.StatutMission statut,
            String modeExecution,
            List<Long> chauffeurIds,
            List<Long> vehiculeIds,
            String dateDebut,
            String dateFin,
            String search
    ) {
        List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();

        if (statut != null) {
            predicates.add(cb.equal(root.get("statut"), statut));
        }

        if (modeExecution != null && !modeExecution.isBlank()) {
            predicates.add(cb.equal(root.get("modeExecution"), com.transport.tms.domain.enums.ModeExecution.valueOf(modeExecution)));
        }

        if (vehiculeIds != null && !vehiculeIds.isEmpty()) {
            predicates.add(root.get("vehicule").get("id").in(vehiculeIds));
        }

        if (chauffeurIds != null && !chauffeurIds.isEmpty()) {
            var sq = query.subquery(Long.class);
            var slotRoot = sq.from(com.transport.tms.domain.entity.fleet.MissionChauffeurSlot.class);
            sq.select(cb.literal(1L)).where(
                    cb.equal(slotRoot.get("mission"), root),
                    slotRoot.get("chauffeur").get("id").in(chauffeurIds)
            );
            predicates.add(cb.exists(sq));
        }

        if (dateDebut != null && !dateDebut.isBlank()) {
            java.time.LocalDateTime start = java.time.LocalDate.parse(dateDebut).atStartOfDay();
            predicates.add(cb.greaterThanOrEqualTo(root.get("plannedDeparture"), start));
        }

        if (dateFin != null && !dateFin.isBlank()) {
            java.time.LocalDateTime end = java.time.LocalDate.parse(dateFin).atTime(23, 59, 59);
            predicates.add(cb.lessThanOrEqualTo(root.get("plannedDeparture"), end));
        }

        if (search != null && !search.isBlank()) {
            String term = search.trim();
            String searchLike = "%" + term.toLowerCase() + "%";

            List<jakarta.persistence.criteria.Predicate> searchOrs = new ArrayList<>();
            searchOrs.add(cb.like(cb.lower(root.get("reference")), searchLike));
            searchOrs.add(cb.like(cb.lower(root.get("title")), searchLike));
            searchOrs.add(cb.like(cb.lower(root.get("departureLocation")), searchLike));
            searchOrs.add(cb.like(cb.lower(root.get("arrivalLocation")), searchLike));
            searchOrs.add(cb.like(root.get("revenue").as(String.class), searchLike));
            searchOrs.add(cb.like(root.get("montantCommission").as(String.class), searchLike));

            try {
                java.math.BigDecimal searchNum = new java.math.BigDecimal(term.replace(",", "."));
                searchOrs.add(cb.equal(root.get("revenue"), searchNum));
                searchOrs.add(cb.equal(root.get("montantCommission"), searchNum));
            } catch (Exception ignored) {
            }

            try {
                var partnerJoin = root.join("partenaire", jakarta.persistence.criteria.JoinType.LEFT);
                searchOrs.add(cb.like(cb.lower(partnerJoin.get("nom")), searchLike));
            } catch (Exception ignored) {
            }

            try {
                var sq = query.subquery(Long.class);
                var slotRoot = sq.from(com.transport.tms.domain.entity.fleet.MissionChauffeurSlot.class);
                var chauffeurSearchJoin = slotRoot.join("chauffeur", jakarta.persistence.criteria.JoinType.INNER);
                sq.select(cb.literal(1L)).where(
                        cb.equal(slotRoot.get("mission"), root),
                        cb.or(
                                cb.like(cb.lower(chauffeurSearchJoin.get("nom")), searchLike),
                                cb.like(cb.lower(chauffeurSearchJoin.get("prenom")), searchLike)
                        )
                );
                searchOrs.add(cb.exists(sq));
            } catch (Exception ignored) {
            }

            predicates.add(cb.or(searchOrs.toArray(new jakarta.persistence.criteria.Predicate[0])));
        }

        return predicates;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MissionResponse> findAll(
            Pageable pageable,
            Mission.StatutMission statut,
            String modeExecution,
            List<Long> chauffeurIds,
            List<Long> vehiculeIds,
            String dateDebut,
            String dateFin,
            String search
    ) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (!estGestion(auth)) {
            throw new AccessDeniedException(
                    "Accès réservé aux rôles de gestion. Utilisez /fleet/missions/chauffeur/{chauffeurId} pour vos propres missions.");
        }

        Pageable effectivePageable = pageable.getSort().isSorted()
                ? pageable
                : org.springframework.data.domain.PageRequest.of(
                        pageable.getPageNumber(),
                        pageable.getPageSize(),
                        org.springframework.data.domain.Sort.by(
                                org.springframework.data.domain.Sort.Direction.DESC, "plannedDeparture"));

        org.springframework.data.jpa.domain.Specification<Mission> spec = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = buildMissionPredicates(
                    root, query, cb, statut, modeExecution, chauffeurIds, vehiculeIds, dateDebut, dateFin, search);
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };

        log.debug("Récupération paginée et filtrée des missions (page={}, size={})",
                effectivePageable.getPageNumber(), effectivePageable.getPageSize());
        Page<Mission> page = missionRepository.findAll(spec, effectivePageable);
        if (page.isEmpty()) {
            return Page.empty(effectivePageable);
        }

        List<Long> ids = page.getContent().stream().map(Mission::getId).toList();
        entityManager.clear();
        java.util.Map<Long, Mission> hydratedById = missionRepository.findAllWithAssociationsByIdIn(ids).stream()
                .collect(java.util.stream.Collectors.toMap(Mission::getId, java.util.function.Function.identity()));

        return page.map(m -> mapper.toResponse(hydratedById.getOrDefault(m.getId(), m)));
    }

    @Override
    @Transactional(readOnly = true)
    public MissionSummaryResponse getSummary(
            Mission.StatutMission statut,
            String modeExecution,
            List<Long> chauffeurIds,
            List<Long> vehiculeIds,
            String dateDebut,
            String dateFin,
            String search
    ) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!estGestion(auth)) {
            throw new AccessDeniedException("Accès réservé aux rôles de gestion.");
        }

        jakarta.persistence.criteria.CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        jakarta.persistence.criteria.CriteriaQuery<jakarta.persistence.Tuple> cq = cb.createTupleQuery();
        jakarta.persistence.criteria.Root<Mission> root = cq.from(Mission.class);

        List<jakarta.persistence.criteria.Predicate> predicates = buildMissionPredicates(
                root, cq, cb, statut, modeExecution, chauffeurIds, vehiculeIds, dateDebut, dateFin, search);

        jakarta.persistence.criteria.Expression<java.math.BigDecimal> netCase = cb.<java.math.BigDecimal>selectCase()
                .when(
                        root.get("modeExecution").in(
                                com.transport.tms.domain.enums.ModeExecution.SUBCONTRACTED,
                                com.transport.tms.domain.enums.ModeExecution.PARTNER_MISSION),
                        cb.coalesce(root.get("montantCommission"), java.math.BigDecimal.ZERO)
                )
                .otherwise(java.math.BigDecimal.ZERO);

        cq.multiselect(
                cb.coalesce(cb.sum(root.get("revenue")), java.math.BigDecimal.ZERO).alias("totalRevenue"),
                cb.coalesce(cb.sum(netCase), java.math.BigDecimal.ZERO).alias("totalNet"),
                cb.coalesce(cb.sum(root.get("totalCost")), java.math.BigDecimal.ZERO).alias("totalCost"),
                cb.coalesce(cb.sum(root.get("fuelCost")), java.math.BigDecimal.ZERO).alias("totalFuel"),
                cb.coalesce(cb.sum(root.get("tollCost")), java.math.BigDecimal.ZERO).alias("totalToll"),
                cb.coalesce(cb.sum(root.get("otherExpenses")), java.math.BigDecimal.ZERO).alias("totalOtherExpenses"),
                cb.count(root).alias("totalCount")
        );

        if (!predicates.isEmpty()) {
            cq.where(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        }

        jakarta.persistence.Tuple tuple = entityManager.createQuery(cq).getSingleResult();
        return MissionSummaryResponse.builder()
                .totalRevenue(tuple.get("totalRevenue", java.math.BigDecimal.class))
                .totalNet(tuple.get("totalNet", java.math.BigDecimal.class))
                .totalCost(tuple.get("totalCost", java.math.BigDecimal.class))
                .totalFuel(tuple.get("totalFuel", java.math.BigDecimal.class))
                .totalToll(tuple.get("totalToll", java.math.BigDecimal.class))
                .totalOtherExpenses(tuple.get("totalOtherExpenses", java.math.BigDecimal.class))
                .totalCount(tuple.get("totalCount", Long.class))
                .build();
    }


    @Override
    @Transactional(readOnly = true)
    public List<MissionResponse> findByVehicule(Long vehiculeId) {
        return missionRepository.findByVehiculeWithAssociationsOrderByPlannedDepartureDesc(vehiculeId)
                .stream().map(mapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MissionResponse> findByChauffeur(Long chauffeurId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (!estGestion(auth)) {
            UserPrincipal utilisateur = utilisateurConnecte(auth);
            Chauffeur chauffeurConnecte = chauffeurRepository.findByUtilisateurId(utilisateur.getId())
                    .orElseThrow(() -> new AccessDeniedException("Profil chauffeur introuvable pour cet utilisateur"));

            if (!chauffeurConnecte.getId().equals(chauffeurId)) {
                throw new AccessDeniedException("Vous ne pouvez consulter que vos propres missions");
            }
        }

        return missionRepository.findByChauffeurWithAssociationsOrderByPlannedDepartureDesc(chauffeurId)
                .stream().map(mapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MissionResponse> findEnCours() {
        return missionRepository.findByStatutWithAssociations(Mission.StatutMission.IN_PROGRESS)
                .stream().map(mapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MissionResponse> findEnAttenteApprobation() {
        return missionRepository.findEnAttenteApprobation()
                .stream().map(mapper::toResponse).toList();
    }


    @Override
    public MissionResponse demarrer(Long id, java.math.BigDecimal mileageAtDeparture) {
        Mission mission = findEntityById(id);
        mission.demarrer();

        Vehicule vehicule = mission.getVehicule();
        if (vehicule != null) {
            if (mileageAtDeparture != null) {
                mission.setMileageAtDeparture(mileageAtDeparture);
                vehicule.setKilometrageActuel(mileageAtDeparture);
            }
            vehicule.setStatut(StatutVehicule.EN_MISSION);
            vehiculeRepository.save(vehicule);
        } else if (mileageAtDeparture != null) {
            mission.setMileageAtDeparture(mileageAtDeparture);
        }

        for (com.transport.tms.domain.entity.fleet.MissionChauffeurSlot slot : mission.getChauffeurSlots()) {
            Chauffeur chauffeur = slot.getChauffeur();
            if (chauffeur != null) {
                chauffeur.setStatut(StatutChauffeur.EN_MISSION);
                chauffeurRepository.save(chauffeur);
            }
        }

        log.info("Mission {} démarrée (km départ: {})",
                mission.getReference(), mileageAtDeparture);
        return mapper.toResponse(missionRepository.save(mission));
    }

    @Override
    public MissionResponse cloturer(Long id, java.math.BigDecimal mileageAtReturn) {
        Mission mission = findEntityById(id);

        Vehicule vehicule = mission.getVehicule();
        if (vehicule != null) {
            if (mileageAtReturn != null) {
                mission.setMileageAtReturn(mileageAtReturn);
                vehicule.setKilometrageActuel(mileageAtReturn);
            }
            vehicule.setStatut(StatutVehicule.DISPONIBLE);
            vehiculeRepository.save(vehicule);
        } else if (mileageAtReturn != null) {
            mission.setMileageAtReturn(mileageAtReturn);
        }

        mission.cloturer();

        for (com.transport.tms.domain.entity.fleet.MissionChauffeurSlot slot : mission.getChauffeurSlots()) {
            Chauffeur chauffeur = slot.getChauffeur();
            if (chauffeur != null) {
                chauffeur.setStatut(StatutChauffeur.DISPONIBLE);
                chauffeurRepository.save(chauffeur);
            }
        }

        log.info("Mission {} clôturée (km retour: {})", mission.getReference(), mileageAtReturn);
        return mapper.toResponse(missionRepository.save(mission));
    }

    @Override
    public MissionResponse annuler(Long id, String motif) {
        Mission mission = findEntityById(id);
        if (mission.getStatut() == Mission.StatutMission.COMPLETED) {
            throw new InvalidOperationException("Une mission complétée ne peut pas être annulée");
        }

        // Libérer véhicule et chauffeur si déjà en mission (MS-06)
        if (mission.getStatut() == Mission.StatutMission.IN_PROGRESS) {
            if (mission.getVehicule() != null) {
                mission.getVehicule().setStatut(StatutVehicule.DISPONIBLE);
                vehiculeRepository.save(mission.getVehicule());
            }
            for (com.transport.tms.domain.entity.fleet.MissionChauffeurSlot slot : mission.getChauffeurSlots()) {
                Chauffeur chauffeur = slot.getChauffeur();
                if (chauffeur != null) {
                    chauffeur.setStatut(StatutChauffeur.DISPONIBLE);
                    chauffeurRepository.save(chauffeur);
                }
            }
        }

        mission.setStatut(Mission.StatutMission.CANCELLED);
        mission.setNotes((mission.getNotes() != null ? mission.getNotes() + "\n" : "")
                + "Annulé : " + motif);
        return mapper.toResponse(missionRepository.save(mission));
    }

    @Override
    public DepenseMissionResponse addDepense(Long id, DepenseMissionRequest request, org.springframework.web.multipart.MultipartFile receipt) {
        Mission mission = findEntityById(id);
        if (mission.getStatut() == Mission.StatutMission.COMPLETED
                || mission.getStatut() == Mission.StatutMission.CANCELLED) {
            throw new InvalidOperationException(
                    "Impossible d'ajouter une dépense à une mission clôturée/annulée");
        }
        DepenseMission depense = mapper.toDepenseEntity(request);
        depense.setMission(mission);

        String filePath = null;
        if (receipt != null && !receipt.isEmpty()) {
            filePath = fileStorageService.store(receipt);
            depense.setReceiptPath(filePath);
        }

        DepenseMission saved = depenseMissionRepository.save(depense);

        // Si la dépense est de type carburant, on ajoute un plein carburant automatiquement
        if (depense.getExpenseType() == DepenseMission.TypeDepense.FUEL) {
            com.transport.tms.domain.entity.fleet.PleinCarburant plein = new com.transport.tms.domain.entity.fleet.PleinCarburant();
            plein.setReference("FUEL-" + System.currentTimeMillis());
            plein.setVehicule(mission.getVehicule());
            plein.setChauffeur(mission.getChauffeurSlots().isEmpty() ? null : mission.getChauffeurSlots().get(0).getChauffeur());
            plein.setMission(mission);
            plein.setFillingDate(depense.getExpenseDate());
            plein.setFuelType(mission.getVehicule().getTypeCarburant() != null ? mission.getVehicule().getTypeCarburant().name() : "DIESEL");
            plein.setQuantityLiters(request.quantityLiters() != null ? request.quantityLiters() : java.math.BigDecimal.ONE);
            plein.setPricePerLiter(request.pricePerLiter() != null ? request.pricePerLiter() : depense.getMontant());
            plein.setMileageBefore(request.mileageBefore());
            plein.setMileageAfter(request.mileageAfter());
            plein.setIsFullTank(request.isFullTank() != null ? request.isFullTank() : true);
            plein.setReceiptNumber(request.receiptNumber());
            plein.setNotes("Plein lié à la mission " + mission.getReference() + (depense.getDescription() != null ? " - " + depense.getDescription() : ""));
            plein.setProofFilePath(filePath);

            plein.calculerConsommation();
            pleinCarburantRepository.save(plein);

            if (request.mileageAfter() != null) {
                Vehicule vehicule = mission.getVehicule();
                vehicule.setKilometrageActuel(request.mileageAfter());
                vehiculeRepository.save(vehicule);
            }
        } else if (depense.getExpenseType() == DepenseMission.TypeDepense.TOLL) {
            com.transport.tms.domain.entity.fleet.Peage peage = new com.transport.tms.domain.entity.fleet.Peage();
            peage.setReference("PEAGE-" + System.currentTimeMillis());
            peage.setVehicule(mission.getVehicule());
            peage.setChauffeur(mission.getChauffeurSlots().isEmpty() ? null : mission.getChauffeurSlots().get(0).getChauffeur());
            peage.setMission(mission);
            peage.setDatePassage(depense.getExpenseDate());
            peage.setAmountHT(request.amountHT() != null ? request.amountHT() : depense.getMontant());
            peage.setAmountTTC(depense.getMontant());
            peage.setTvaRate(request.tvaRate() != null ? request.tvaRate() : java.math.BigDecimal.valueOf(20));
            peage.setTvaAmount(request.tvaAmount());
            peage.setNotes("Péage lié à la mission " + mission.getReference() + (depense.getDescription() != null ? " - " + depense.getDescription() : ""));
            peage.setProofFilePath(filePath);
            peageRepository.save(peage);
        } else {
            // MEAL, LODGING, REPAIR, OTHER → créer une DepenseDiverse automatiquement
            // Uniquement si la mission a un chauffeur (champ obligatoire dans DepenseDiverse)
            com.transport.tms.domain.entity.fleet.Chauffeur chauffeurMission =
                    mission.getChauffeurSlots().isEmpty() ? null : mission.getChauffeurSlots().get(0).getChauffeur();
            if (chauffeurMission != null) {
                com.transport.tms.domain.entity.fleet.DepenseDiverse diverse = new com.transport.tms.domain.entity.fleet.DepenseDiverse();
                diverse.setReference("DIV-" + mission.getReference() + "-" + System.currentTimeMillis());
                diverse.setAmountTTC(depense.getMontant());
                diverse.setDateDepense(depense.getExpenseDate() != null ? depense.getExpenseDate() : java.time.LocalDateTime.now());
                diverse.setNotes("Dépense liée à la mission " + mission.getReference() + (depense.getDescription() != null ? " - " + depense.getDescription() : ""));
                diverse.setProofFilePath(filePath);
                diverse.setChauffeur(chauffeurMission);
                diverse.setVehicule(mission.getVehicule());

                // Mapping TypeDepense → CategorieDepense
                com.transport.tms.domain.enums.CategorieDepense categorie;
                switch (depense.getExpenseType()) {
                    case MEAL     -> categorie = com.transport.tms.domain.enums.CategorieDepense.REPAS;
                    case LODGING  -> categorie = com.transport.tms.domain.enums.CategorieDepense.HEBERGEMENT;
                    case REPAIR   -> categorie = com.transport.tms.domain.enums.CategorieDepense.REPARATION_URGENTE;
                    default       -> categorie = com.transport.tms.domain.enums.CategorieDepense.AUTRE;
                }
                diverse.setCategorie(categorie);
                depenseDiverseRepository.save(diverse);
            }
        }

        mission.getDepenses().add(saved);
        mission.recalculerCoutTotal();
        missionRepository.save(mission);

        return mapper.toDepenseResponse(saved);
    }


    @Override
    @Transactional(readOnly = true)
    public List<DepenseMissionResponse> findDepenses(Long id) {
        findEntityById(id); // vérifier existence
        return depenseMissionRepository.findByMissionId(id)
                .stream().map(mapper::toDepenseResponse).toList();
    }

    @Override
    public void removeDepense(Long id, Long depenseId) {
        Mission mission = findEntityById(id);
        if (mission.getStatut() == Mission.StatutMission.COMPLETED) {
            throw new InvalidOperationException(
                    "Impossible de supprimer une dépense d'une mission clôturée");
        }
        depenseMissionRepository.deleteById(depenseId);

        mission.getDepenses().removeIf(d -> d.getId().equals(depenseId));
        mission.recalculerCoutTotal();
        missionRepository.save(mission);
    }

    @Override
    public void delete(Long id) {
        Mission mission = findEntityById(id);
        if (mission.getLetterMissionPath() != null) {
            try {
                fileStorageService.delete(mission.getLetterMissionPath(), "");
            } catch (Exception e) {
                log.warn("Impossible de supprimer la lettre de mission: {}", e.getMessage());
            }
        }
        if (mission.getCmrPath() != null) {
            try {
                fileStorageService.delete(mission.getCmrPath(), "");
            } catch (Exception e) {
                log.warn("Impossible de supprimer le document CMR: {}", e.getMessage());
            }
        }
        
        // 1. Découpler pleins et péages liés à la mission
        missionRepository.unbindFuelFillings(id);
        missionRepository.unbindPeages(id);
        
        // 2. Supprimer les références dans la table mission_chauffeur
        missionRepository.deleteMissionChauffeurNative(id);

        // 3. Vider les collections enfants (slots chauffeurs et dépenses de mission)
        mission.getChauffeurSlots().clear();
        mission.getDepenses().clear();
        missionRepository.saveAndFlush(mission);

        // 4. Supprimer la mission
        missionRepository.delete(mission);
    }

    @Override
    public org.springframework.core.io.Resource getDepenseReceipt(Long id, Long depenseId) {
        DepenseMission depense = depenseMissionRepository.findById(depenseId)
                .orElseThrow(() -> new EntityNotFoundException("Dépense introuvable"));
        if (depense.getReceiptPath() == null || depense.getReceiptPath().isBlank()) {
            throw new EntityNotFoundException("Aucun justificatif attaché à cette dépense");
        }
        return fileStorageService.load(depense.getReceiptPath());
    }

    // ── Validations métier ────────────────────────────────────

    private void validerDisponibiliteVehicule(Vehicule vehicule) {
        if (vehicule.getStatut() != StatutVehicule.DISPONIBLE) {
            throw new InvalidOperationException(
                    "Le véhicule " + vehicule.getReference()
                            + " n'est pas disponible (statut: " + vehicule.getStatut() + ")");
        }
    }

    private void validerDisponibiliteChauffeur(Chauffeur chauffeur) {
        if (chauffeur.getStatut() != StatutChauffeur.DISPONIBLE) {
            throw new InvalidOperationException(
                    "Le chauffeur " + chauffeur.getNom() + " " + chauffeur.getPrenom()
                            + " n'est pas disponible (statut: " + chauffeur.getStatut() + ")");
        }
    }

    private void validerPermisVehicule(Chauffeur chauffeur) {
        if (chauffeur.getDateExpirationPermis() != null
                && chauffeur.getDateExpirationPermis().isBefore(LocalDate.now())) {
            throw new InvalidOperationException(
                    "Le permis du chauffeur " + chauffeur.getNom()
                            + " " + chauffeur.getPrenom() + " est expiré");
        }
    }

    // ── Méthodes internes ─────────────────────────────────────

    private Mission findEntityById(Long id) {
        return missionRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Mission introuvable avec l'ID = " + id));
    }

    private Vehicule findVehiculeById(Long id) {
        return vehiculeRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Véhicule introuvable avec l'ID = " + id));
    }

    private java.time.LocalDateTime parseSlotDateTime(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            // Gérer "yyyy-MM-dd'T'HH:mm" (16 chars) ou "yyyy-MM-dd'T'HH:mm:ss"
            if (s.length() == 16) s = s + ":00";
            return java.time.LocalDateTime.parse(s, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (Exception e) {
            log.warn("Impossible de parser la date/heure du créneau : {}", s);
            return null;
        }
    }

    private Chauffeur findChauffeurById(Long id) {
        return chauffeurRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Chauffeur introuvable avec l'ID = " + id));
    }

    /**
     * Génère une référence unique du type MSN-{annee}-{numero}, en se basant sur
     * la dernière référence réellement enregistrée pour l'année en cours
     * (et non sur un simple count() qui peut créer des doublons si des
     * missions ont été supprimées ou en cas d'accès concurrent).
     * Une boucle de vérification/retry protège contre les collisions résiduelles.
     */
    private String genererReferenceUnique() {
        String reference;
        int tentative = 0;
        do {
            reference = generateReference();
            tentative++;
            if (tentative > MAX_TENTATIVES_REFERENCE) {
                throw new IllegalStateException(
                        "Impossible de générer une référence mission unique après "
                                + MAX_TENTATIVES_REFERENCE + " tentatives");
            }
        } while (missionRepository.existsByReference(reference));
        return reference;
    }

    private String generateReference() {
        int annee = LocalDate.now().getYear();
        int prochainNumero = missionRepository.findLastReferenceForYear(annee)
                .map(this::extraireNumeroSuivant)
                .orElse(1);
        return String.format("MSN-%d-%04d", annee, prochainNumero);
    }

    private int extraireNumeroSuivant(String derniereReference) {
        try {
            String[] parts = derniereReference.split("-");
            int dernierNumero = Integer.parseInt(parts[parts.length - 1]);
            return dernierNumero + 1;
        } catch (Exception e) {
            log.warn("Impossible de parser la référence '{}', fallback sur count()", derniereReference);
            return (int) missionRepository.count() + 1;
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<MissionResponse> findMesMissions() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        log.info("findMesMissions - User: {}, Authorities: {}",
                auth != null ? auth.getName() : "null",
                auth != null ? auth.getAuthorities() : "null");

        // Admin / SuperAdmin → toutes les missions
        if (estGestion(auth)) {
            return missionRepository.findAllWithAssociations().stream()
                    .map(mapper::toResponse).toList();
        }

        // Chauffeur → ses propres missions uniquement
        UserPrincipal utilisateur = utilisateurConnecte(auth);
        Chauffeur chauffeur = chauffeurRepository.findByUtilisateurId(utilisateur.getId())
                .orElseThrow(() -> new AccessDeniedException("Aucun profil chauffeur lié à cet utilisateur"));

        return missionRepository.findByChauffeurWithAssociationsOrderByPlannedDepartureDesc(chauffeur.getId())
                .stream().map(mapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DepenseMissionResponse> findAllTolls(Pageable pageable) {
        return depenseMissionRepository.findByExpenseTypeOrderByExpenseDateDesc(
                DepenseMission.TypeDepense.TOLL, pageable).map(mapper::toDepenseResponse);
    }
}