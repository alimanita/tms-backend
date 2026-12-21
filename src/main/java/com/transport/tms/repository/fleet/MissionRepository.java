package com.transport.tms.repository.fleet;


import com.transport.tms.domain.entity.fleet.Mission;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

@Repository
public interface MissionRepository extends JpaRepository<Mission, Long>, JpaSpecificationExecutor<Mission> {

    Optional<Mission> findByReference(String reference);

    boolean existsByReference(String reference);


    @Query("SELECT m.reference FROM Mission m WHERE m.reference LIKE CONCAT('MSN-', :annee, '-%') ORDER BY m.reference DESC LIMIT 1")
    Optional<String> findLastReferenceForYear(@Param("annee") int annee);
    boolean existsByTitle(String title);
    boolean existsByTitleAndIdNot(String title, Long id);

    @Query("""
        SELECT DISTINCT m FROM Mission m
        LEFT JOIN FETCH m.vehicule v
        LEFT JOIN FETCH m.chauffeurSlots cs
        LEFT JOIN FETCH cs.chauffeur c
        WHERE m.statut = com.transport.tms.domain.entity.fleet.Mission.StatutMission.COMPLETED
        AND (COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt) BETWEEN :debut AND :fin)
        AND (:filterVehicule = false OR v.id IN :vehiculeIds)
        AND (:filterChauffeur = false OR c.id IN :chauffeurIds)
    """)
    List<Mission> findForBilanExploitation(
            @org.springframework.data.repository.query.Param("debut") java.time.LocalDateTime debut,
            @org.springframework.data.repository.query.Param("fin") java.time.LocalDateTime fin,
            @org.springframework.data.repository.query.Param("vehiculeIds") List<Long> vehiculeIds,
            @org.springframework.data.repository.query.Param("filterVehicule") boolean filterVehicule,
            @org.springframework.data.repository.query.Param("chauffeurIds") List<Long> chauffeurIds,
            @org.springframework.data.repository.query.Param("filterChauffeur") boolean filterChauffeur);

    // Par statut
    Page<Mission> findByStatut(Mission.StatutMission statut, Pageable pageable);

    List<Mission> findByStatut(Mission.StatutMission statut);

    List<Mission> findByStatutIn(List<Mission.StatutMission> statuts);

    // Par véhicule
    List<Mission> findByVehiculeIdOrderByPlannedDepartureDesc(Long vehiculeId);

    Page<Mission> findByVehiculeId(Long vehiculeId, Pageable pageable);

    // Par chauffeur
    List<Mission> findByChauffeurSlotsChauffeurIdOrderByPlannedDepartureDesc(Long chauffeurId);

    Page<Mission> findByChauffeurSlotsChauffeurId(Long chauffeurId, Pageable pageable);

    // Missions en cours pour un véhicule (vérification disponibilité)
    boolean existsByVehiculeIdAndStatutIn(
            Long vehiculeId, List<Mission.StatutMission> statuts);

    // Missions en cours pour un chauffeur
    boolean existsByChauffeurSlotsChauffeurIdAndStatutIn(
            Long chauffeurId, List<Mission.StatutMission> statuts);

    // Missions entre deux dates
    @Query("""
            SELECT m FROM Mission m
            WHERE m.plannedDeparture BETWEEN :debut AND :fin
            ORDER BY m.plannedDeparture ASC
            """)
    List<Mission> findEntre(
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    // Missions en retard (IN_PROGRESS dépassant la date retour prévue)
    @Query("""
            SELECT m FROM Mission m
            WHERE m.statut = 'IN_PROGRESS'
            AND m.plannedReturn < :now
            """)
    List<Mission> findEnRetard(@Param("now") LocalDateTime now);

    // Coût total missions du mois
    @Query("""
            SELECT COALESCE(SUM(m.totalCost), 0)
            FROM Mission m
            WHERE m.statut = 'COMPLETED'
            AND EXTRACT(YEAR FROM m.actualReturn) = :annee
            AND EXTRACT(MONTH FROM m.actualReturn) = :mois
            """)
    BigDecimal sumCoutMissions(
            @Param("annee") int annee,
            @Param("mois") int mois);

    // Comptage par statut
    long countByStatut(Mission.StatutMission statut);

    // Missions en attente d'approbation
    @Query("""
            SELECT m FROM Mission m
            WHERE m.statut = 'PLANNED'
            ORDER BY m.plannedDeparture ASC
            """)
    List<Mission> findEnAttenteApprobation();
    long countByChauffeurSlotsChauffeurIdAndStatut(Long chauffeurId, Mission.StatutMission statut);

    long countByChauffeurSlotsChauffeurIdAndStatutAndActualReturnBetween(
            Long chauffeurId, Mission.StatutMission statut,
            LocalDateTime debut, LocalDateTime fin);

    // --- Aggregations pour les Rapports ---
    @Query("SELECT CONCAT(c.prenom, ' ', c.nom), COUNT(m) FROM Mission m JOIN m.chauffeurSlots cs JOIN cs.chauffeur c GROUP BY c.id, c.prenom, c.nom")
    List<Object[]> countMissionsByDriver();

    @Query("SELECT m.statut, COUNT(m) FROM Mission m GROUP BY m.statut")
    List<Object[]> countMissionsByStatus();

    @Query("SELECT CONCAT(c.prenom, ' ', c.nom), SUM(m.mileageAtReturn - m.mileageAtDeparture) FROM Mission m JOIN m.chauffeurSlots cs JOIN cs.chauffeur c WHERE m.mileageAtReturn IS NOT NULL AND m.mileageAtDeparture IS NOT NULL GROUP BY c.id, c.prenom, c.nom")
    List<Object[]> sumMileageByDriver();

    @Query("SELECT EXTRACT(MONTH FROM m.actualReturn), SUM(m.revenue) FROM Mission m WHERE m.statut = 'COMPLETED' AND m.actualReturn IS NOT NULL GROUP BY EXTRACT(MONTH FROM m.actualReturn)")
    List<Object[]> sumRevenueByMonth();

    // --- Dashboard KPIs ---

    /** Somme de tous les revenus des missions clôturées (tout le temps). */
    @Query("SELECT COALESCE(SUM(m.revenue), 0) FROM Mission m WHERE m.statut = 'COMPLETED' AND m.revenue IS NOT NULL")
    BigDecimal sumAllRevenue();

    /** Somme des coûts de toutes les missions clôturées (tout le temps). */
    @Query("SELECT COALESCE(SUM(m.totalCost), 0) FROM Mission m WHERE m.statut = 'COMPLETED' AND m.totalCost IS NOT NULL")
    BigDecimal sumAllMissionCost();
    
    @Query("SELECT COALESCE(SUM(m.tollCost), 0) FROM Mission m WHERE m.statut = 'COMPLETED' AND m.tollCost IS NOT NULL")
    BigDecimal sumAllTollCost();

    @Query("SELECT COALESCE(SUM(m.fuelCost), 0) FROM Mission m WHERE m.statut = 'COMPLETED' AND m.fuelCost IS NOT NULL")
    BigDecimal sumAllFuelCost();

    /** Revenus mensuels (6 derniers mois) pour le graphique du dashboard. */
    @Query("""
        SELECT EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn), COALESCE(SUM(m.revenue), 0)
        FROM Mission m
        WHERE m.statut = 'COMPLETED'
        AND m.actualReturn IS NOT NULL
        AND m.actualReturn >= :fromDate
        GROUP BY EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn)
        ORDER BY EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn)
        """)
    List<Object[]> sumRevenueByYearMonth(@Param("fromDate") LocalDateTime fromDate);
    @Query("""
        SELECT EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn), COALESCE(SUM(m.totalCost - COALESCE(m.fuelCost, 0) - COALESCE(m.tollCost, 0)), 0)
        FROM Mission m
        WHERE m.statut = 'COMPLETED'
        AND m.actualReturn IS NOT NULL
        AND m.totalCost IS NOT NULL
        AND m.actualReturn >= :fromDate
        GROUP BY EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn)
        ORDER BY EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn)
        """)
    List<Object[]> sumCostByYearMonth(@Param("fromDate") LocalDateTime fromDate);

    // ── RAPPORT CHAUFFEUR : revenus & coûts par mois pour un chauffeur ─────────
    @Query("""
        SELECT EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn),
               COALESCE(SUM(m.revenue), 0), COALESCE(SUM(m.totalCost), 0), COUNT(m)
        FROM Mission m
        WHERE m.statut = 'COMPLETED'
        AND m.actualReturn IS NOT NULL
        AND (:chauffeurId IS NULL OR EXISTS (SELECT 1 FROM m.chauffeurSlots cs JOIN cs.chauffeur c WHERE c.id = :chauffeurId))
        AND m.actualReturn BETWEEN :debut AND :fin
        GROUP BY EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn)
        ORDER BY EXTRACT(YEAR FROM m.actualReturn), EXTRACT(MONTH FROM m.actualReturn)
        """)
    List<Object[]> statsChauffeurParMois(
            @Param("chauffeurId") Long chauffeurId,
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    // ── NOUVEAU RAPPORT CHAUFFEUR (Période Unique) ─────────────────────────────
    @Query("""
        SELECT c.id, c.nom, c.prenom, c.valeurSalaire, c.typeSalaire,
               COALESCE(SUM(m.revenue), 0), COALESCE(SUM(m.totalCost), 0), COUNT(m)
        FROM Mission m
        JOIN m.chauffeurSlots cs JOIN cs.chauffeur c
        WHERE m.statut = com.transport.tms.domain.entity.fleet.Mission.StatutMission.COMPLETED
        AND COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt) BETWEEN :debut AND :fin
        GROUP BY c.id, c.nom, c.prenom, c.valeurSalaire, c.typeSalaire
        ORDER BY c.nom ASC
        """)
    List<Object[]> statsTousChauffeursSurPeriode(
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    @Query("""
        SELECT m.id, m.reference, COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt), m.revenue, m.totalCost
        FROM Mission m
        JOIN m.chauffeurSlots cs JOIN cs.chauffeur c
        WHERE m.statut = com.transport.tms.domain.entity.fleet.Mission.StatutMission.COMPLETED
        AND c.id = :chauffeurId
        AND COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt) BETWEEN :debut AND :fin
        ORDER BY COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt) DESC
        """)
    List<Object[]> missionsChauffeurSurPeriode(
            @Param("chauffeurId") Long chauffeurId,
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    // ── RAPPORT AMAZON filtré par période : revenus par mois ──────────────────
    @Query("""
        SELECT EXTRACT(MONTH FROM COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt)), COALESCE(SUM(m.revenue), 0)
        FROM Mission m
        WHERE m.statut = com.transport.tms.domain.entity.fleet.Mission.StatutMission.COMPLETED
        AND COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt) BETWEEN :debut AND :fin
        GROUP BY EXTRACT(MONTH FROM COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt))
        ORDER BY EXTRACT(MONTH FROM COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt))
        """)
    List<Object[]> sumRevenueByMonthBetween(
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    @Query("""
        SELECT EXTRACT(YEAR FROM COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt)), COALESCE(SUM(m.revenue), 0)
        FROM Mission m
        WHERE m.statut = com.transport.tms.domain.entity.fleet.Mission.StatutMission.COMPLETED
        AND EXTRACT(YEAR FROM COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt)) BETWEEN :anDebut AND :anFin
        GROUP BY EXTRACT(YEAR FROM COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt))
        ORDER BY EXTRACT(YEAR FROM COALESCE(m.plannedDeparture, m.actualDeparture, m.actualReturn, m.createdAt))
        """)
    List<Object[]> sumRevenueByYearBetween(
            @Param("anDebut") int anDebut,
            @Param("anFin") int anFin);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE PleinCarburant p SET p.mission = null WHERE p.mission.id = :missionId")
    void unbindFuelFillings(@Param("missionId") Long missionId);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE Peage p SET p.mission = null WHERE p.mission.id = :missionId")
    void unbindPeages(@Param("missionId") Long missionId);

    @org.springframework.data.jpa.repository.Modifying
    @Query(value = "DELETE FROM mission_chauffeur WHERE mission_id = :missionId", nativeQuery = true)
    void deleteMissionChauffeurNative(@Param("missionId") Long missionId);

    @Query("""
        SELECT DISTINCT m FROM Mission m
        LEFT JOIN FETCH m.vehicule
        LEFT JOIN FETCH m.partenaire
        LEFT JOIN FETCH m.chauffeurSlots cs
        LEFT JOIN FETCH cs.chauffeur
        WHERE m.id IN :ids
        """)
    List<Mission> findAllWithAssociationsByIdIn(@Param("ids") List<Long> ids);

    @Query("""
        SELECT DISTINCT m FROM Mission m
        LEFT JOIN FETCH m.vehicule
        LEFT JOIN FETCH m.partenaire
        LEFT JOIN FETCH m.chauffeurSlots cs
        LEFT JOIN FETCH cs.chauffeur
        ORDER BY m.plannedDeparture DESC
        """)
    List<Mission> findAllWithAssociations();

    @Query("""
        SELECT DISTINCT m FROM Mission m
        LEFT JOIN FETCH m.vehicule
        LEFT JOIN FETCH m.partenaire
        LEFT JOIN FETCH m.chauffeurSlots cs
        LEFT JOIN FETCH cs.chauffeur
        WHERE EXISTS (
            SELECT 1 FROM m.chauffeurSlots s WHERE s.chauffeur.id = :chauffeurId
        )
        ORDER BY m.plannedDeparture DESC
        """)
    List<Mission> findByChauffeurWithAssociationsOrderByPlannedDepartureDesc(@Param("chauffeurId") Long chauffeurId);

    @Query("""
        SELECT DISTINCT m FROM Mission m
        LEFT JOIN FETCH m.vehicule
        LEFT JOIN FETCH m.partenaire
        LEFT JOIN FETCH m.chauffeurSlots cs
        LEFT JOIN FETCH cs.chauffeur
        WHERE m.vehicule.id = :vehiculeId
        ORDER BY m.plannedDeparture DESC
        """)
    List<Mission> findByVehiculeWithAssociationsOrderByPlannedDepartureDesc(@Param("vehiculeId") Long vehiculeId);

    @Query("""
        SELECT DISTINCT m FROM Mission m
        LEFT JOIN FETCH m.vehicule
        LEFT JOIN FETCH m.partenaire
        LEFT JOIN FETCH m.chauffeurSlots cs
        LEFT JOIN FETCH cs.chauffeur
        WHERE m.statut = :statut
        """)
    List<Mission> findByStatutWithAssociations(@Param("statut") Mission.StatutMission statut);

    @Query("""
        SELECT m FROM Mission m
        WHERE m.vehicule.id = :vehiculeId
        AND m.statut <> com.transport.tms.domain.entity.fleet.Mission.StatutMission.CANCELLED
        AND COALESCE(m.actualDeparture, m.plannedDeparture) <= :fin
        AND COALESCE(m.actualReturn, m.plannedReturn, m.actualDeparture, m.plannedDeparture) >= :debut
        ORDER BY COALESCE(m.actualDeparture, m.plannedDeparture) ASC
        """)
    List<Mission> findByVehiculeOverlapPeriod(
            @Param("vehiculeId") Long vehiculeId,
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    @Query("""
        SELECT m FROM Mission m
        LEFT JOIN FETCH m.vehicule
        WHERE m.vehicule IS NOT NULL
        AND m.statut <> com.transport.tms.domain.entity.fleet.Mission.StatutMission.CANCELLED
        AND COALESCE(m.actualDeparture, m.plannedDeparture) <= :fin
        AND COALESCE(m.actualReturn, m.plannedReturn, m.actualDeparture, m.plannedDeparture) >= :debut
        """)
    List<Mission> findAllWithVehiculeOverlapPeriod(
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);
}

