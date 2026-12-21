package com.transport.tms.repository.fleet;


import com.transport.tms.domain.entity.fleet.PleinCarburant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PleinCarburantRepository extends JpaRepository<PleinCarburant, Long>, JpaSpecificationExecutor<PleinCarburant> {

    Optional<PleinCarburant> findByReference(String reference);

    boolean existsByReference(String reference);

    @Query("""
        SELECT COUNT(p) > 0 FROM PleinCarburant p
        WHERE p.receiptNumber IS NOT NULL
        AND (
            p.receiptNumber = :receiptNumber
            OR REPLACE(REPLACE(REPLACE(REPLACE(UPPER(p.receiptNumber), ' ', ''), '-', ''), '_', ''), '/', '') = :normalizedReceipt
        )
    """)
    boolean existsByReceiptNumber(
            @Param("receiptNumber") String receiptNumber,
            @Param("normalizedReceipt") String normalizedReceipt);

    @Query("""
        SELECT COUNT(p) > 0 FROM PleinCarburant p
        WHERE p.id <> :id
        AND p.receiptNumber IS NOT NULL
        AND (
            p.receiptNumber = :receiptNumber
            OR REPLACE(REPLACE(REPLACE(REPLACE(UPPER(p.receiptNumber), ' ', ''), '-', ''), '_', ''), '/', '') = :normalizedReceipt
        )
    """)
    boolean existsByReceiptNumberAndIdNot(
            @Param("receiptNumber") String receiptNumber,
            @Param("normalizedReceipt") String normalizedReceipt,
            @Param("id") Long id);
    @Query("""
        SELECT COUNT(p) > 0 FROM PleinCarburant p
        WHERE p.chauffeur.id = :chauffeurId
        AND CAST(p.fillingDate AS LocalDate) = CAST(:fillingDate AS LocalDate)
        AND (
            p.amountTTC = :amountTTC
            OR ABS(COALESCE(p.amountTTC, p.quantityLiters * p.pricePerLiter) - :amountTTC) < 0.1
        )
    """)
    boolean existsByChauffeurAndDateAndAmount(
            @Param("chauffeurId") Long chauffeurId,
            @Param("fillingDate") LocalDateTime fillingDate,
            @Param("amountTTC") java.math.BigDecimal amountTTC);

    @Query("""
        SELECT COUNT(p) > 0 FROM PleinCarburant p
        WHERE p.chauffeur.id = :chauffeurId
        AND CAST(p.fillingDate AS LocalDate) = CAST(:fillingDate AS LocalDate)
        AND (
            p.amountTTC = :amountTTC
            OR ABS(COALESCE(p.amountTTC, p.quantityLiters * p.pricePerLiter) - :amountTTC) < 0.1
        )
        AND p.id <> :id
    """)
    boolean existsByChauffeurAndDateAndAmountAndIdNot(
            @Param("chauffeurId") Long chauffeurId,
            @Param("fillingDate") LocalDateTime fillingDate,
            @Param("amountTTC") java.math.BigDecimal amountTTC,
            @Param("id") Long id);
    // ── Doublon strict : même date+heure exacte + même véhicule + même quantité ─
    @Query("""
        SELECT COUNT(p) > 0 FROM PleinCarburant p
        WHERE p.vehicule.id = :vehiculeId
        AND p.fillingDate >= :fillingDateMin AND p.fillingDate < :fillingDateMax
        AND ABS(p.quantityLiters - :quantityLiters) < 0.001
    """)
    boolean existsByVehiculeAndDateHeureAndQuantite(
            @Param("vehiculeId") Long vehiculeId,
            @Param("fillingDateMin") LocalDateTime fillingDateMin,
            @Param("fillingDateMax") LocalDateTime fillingDateMax,
            @Param("quantityLiters") java.math.BigDecimal quantityLiters);

    @Query("""
        SELECT COUNT(p) > 0 FROM PleinCarburant p
        WHERE p.vehicule.id = :vehiculeId
        AND p.fillingDate >= :fillingDateMin AND p.fillingDate < :fillingDateMax
        AND ABS(p.quantityLiters - :quantityLiters) < 0.001
        AND p.id <> :id
    """)
    boolean existsByVehiculeAndDateHeureAndQuantiteAndIdNot(
            @Param("vehiculeId") Long vehiculeId,
            @Param("fillingDateMin") LocalDateTime fillingDateMin,
            @Param("fillingDateMax") LocalDateTime fillingDateMax,
            @Param("quantityLiters") java.math.BigDecimal quantityLiters,
            @Param("id") Long id);


    // ── Fallback : même véhicule + même jour + même montant TTC ────────────────
    @Query("""
        SELECT COUNT(p) > 0 FROM PleinCarburant p
        WHERE p.vehicule.id = :vehiculeId
        AND CAST(p.fillingDate AS LocalDate) = CAST(:fillingDate AS LocalDate)
        AND (
            p.amountTTC = :amountTTC
            OR ABS(COALESCE(p.amountTTC, p.quantityLiters * p.pricePerLiter) - :amountTTC) < 0.1
        )
    """)
    boolean existsByVehiculeAndDateAndAmount(
            @Param("vehiculeId") Long vehiculeId,
            @Param("fillingDate") LocalDateTime fillingDate,
            @Param("amountTTC") java.math.BigDecimal amountTTC);

    @Query("""
        SELECT COUNT(p) > 0 FROM PleinCarburant p
        WHERE p.vehicule.id = :vehiculeId
        AND CAST(p.fillingDate AS LocalDate) = CAST(:fillingDate AS LocalDate)
        AND (
            p.amountTTC = :amountTTC
            OR ABS(COALESCE(p.amountTTC, p.quantityLiters * p.pricePerLiter) - :amountTTC) < 0.1
        )
        AND p.id <> :id
    """)
    boolean existsByVehiculeAndDateAndAmountAndIdNot(
            @Param("vehiculeId") Long vehiculeId,
            @Param("fillingDate") LocalDateTime fillingDate,
            @Param("amountTTC") java.math.BigDecimal amountTTC,
            @Param("id") Long id);


    @Query("""
        SELECT p FROM PleinCarburant p
        WHERE (:vehiculeId IS NULL OR p.vehicule.id = :vehiculeId)
        AND (:chauffeurId IS NULL OR p.chauffeur.id = :chauffeurId)
        AND (:startDate IS NULL OR p.fillingDate >= :startDate)
        AND (:endDate IS NULL OR p.fillingDate <= :endDate)
    """)
    Page<PleinCarburant> findAllFiltered(
            @Param("vehiculeId") Long vehiculeId,
            @Param("chauffeurId") Long chauffeurId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            Pageable pageable);

    @Query("""
        SELECT DISTINCT p FROM PleinCarburant p
        LEFT JOIN FETCH p.vehicule v
        LEFT JOIN FETCH p.chauffeur c
        WHERE p.fillingDate BETWEEN :debut AND :fin
        AND (:filterVehicule = false OR v.id IN :vehiculeIds)
        AND (:filterChauffeur = false OR c.id IN :chauffeurIds OR (c.id IS NULL AND v.id IN (SELECT m.vehicule.id FROM Mission m JOIN m.chauffeurSlots cs WHERE m.statut = com.transport.tms.domain.entity.fleet.Mission.StatutMission.COMPLETED AND cs.chauffeur.id IN :chauffeurIds)))
    """)
    List<PleinCarburant> findStandaloneForBilanExploitation(
            @Param("debut") java.time.LocalDateTime debut,
            @Param("fin") java.time.LocalDateTime fin,
            @Param("vehiculeIds") List<Long> vehiculeIds,
            @Param("filterVehicule") boolean filterVehicule,
            @Param("chauffeurIds") List<Long> chauffeurIds,
            @Param("filterChauffeur") boolean filterChauffeur);

    @Query("SELECT MAX(CAST(SUBSTRING(p.reference, 11) AS int)) FROM PleinCarburant p WHERE p.reference LIKE CONCAT(:prefix, '%')")
    Long findMaxSequenceForYear(@Param("prefix") String prefix);

    List<PleinCarburant> findByVehiculeIdOrderByFillingDateDesc(Long vehiculeId);

    Page<PleinCarburant> findByVehiculeId(Long vehiculeId, Pageable pageable);

    List<PleinCarburant> findByChauffeurIdOrderByFillingDateDesc(Long chauffeurId);

    Page<PleinCarburant> findByChauffeurId(Long chauffeurId, Pageable pageable);

    Optional<PleinCarburant> findTopByVehiculeIdOrderByFillingDateDesc(Long vehiculeId);

    @Query("""
            SELECT COALESCE(SUM(p.quantityLiters * p.pricePerLiter), 0)
            FROM PleinCarburant p
            WHERE FUNCTION('YEAR', p.fillingDate) = :annee
            AND FUNCTION('MONTH', p.fillingDate) = :mois
            """)
    BigDecimal sumCoutCarburantMois(
            @Param("annee") int annee,
            @Param("mois") int mois);

    @Query("SELECT AVG(p.consumptionRate) FROM PleinCarburant p WHERE p.vehicule.id = :vehiculeId AND p.consumptionRate IS NOT NULL")
    Double avgConsommationByVehicule(@Param("vehiculeId") Long vehiculeId);

    List<PleinCarburant> findByVehiculeIdAndFillingDateBetweenOrderByFillingDateDesc(
            Long vehiculeId, LocalDateTime debut, LocalDateTime fin);

    List<PleinCarburant> findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(
            Long vehiculeId, LocalDateTime debut, LocalDateTime fin);

    Optional<PleinCarburant> findTopByVehiculeIdAndFillingDateLessThanEqualOrderByFillingDateDesc(
            Long vehiculeId, LocalDateTime date);

    List<PleinCarburant> findByFillingDateBetweenOrderByFillingDateAsc(
            LocalDateTime debut, LocalDateTime fin);

    // Stats pour le dashboard chauffeur
    long countByChauffeurIdAndFillingDateBetween(
            Long chauffeurId, LocalDateTime debut, LocalDateTime fin);

    @Query("""
            SELECT COALESCE(SUM(p.quantityLiters * p.pricePerLiter), 0)
            FROM PleinCarburant p
            WHERE p.chauffeur.id = :chauffeurId
            AND p.fillingDate BETWEEN :debut AND :fin
            """)
    BigDecimal sumCoutByChauffeurAndPeriode(
            @Param("chauffeurId") Long chauffeurId,
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    // ── RAPPORTS CARBURANT : agrégation par mois (native) ─────────────────────
    @Query(value = """
    SELECT
        EXTRACT(YEAR FROM p.filling_date)::int AS annee,
        EXTRACT(MONTH FROM p.filling_date)::int AS mois,
        COALESCE(SUM(p.quantity_liters), 0) AS litres_totaux,
        COALESCE(SUM(p.quantity_liters * p.price_per_liter), 0) AS cout_total,
        COUNT(*) AS nombre_pleins,
        AVG(p.consumption_rate) AS consommation_moyenne
    FROM fuel_filling p
    WHERE p.filling_date BETWEEN :debut AND :fin
    AND (:vehiculeId IS NULL OR p.vehicle_id = :vehiculeId)
    GROUP BY EXTRACT(YEAR FROM p.filling_date), EXTRACT(MONTH FROM p.filling_date)
    ORDER BY EXTRACT(YEAR FROM p.filling_date), EXTRACT(MONTH FROM p.filling_date)
    """, nativeQuery = true)
    List<Object[]> aggregateParMoisNative(
            @Param("vehiculeId") Long vehiculeId,
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    // ── RAPPORTS CARBURANT : agrégation par année (native) ─────────────────────
    @Query(value = """
    SELECT
        EXTRACT(YEAR FROM p.filling_date)::int AS annee,
        COALESCE(SUM(p.quantity_liters), 0) AS litres_totaux,
        COALESCE(SUM(p.quantity_liters * p.price_per_liter), 0) AS cout_total,
        COUNT(*) AS nombre_pleins
    FROM fuel_filling p
    WHERE EXTRACT(YEAR FROM p.filling_date) BETWEEN :anDebut AND :anFin
    AND (:vehiculeId IS NULL OR p.vehicle_id = :vehiculeId)
    GROUP BY EXTRACT(YEAR FROM p.filling_date)
    ORDER BY EXTRACT(YEAR FROM p.filling_date)
    """, nativeQuery = true)
    List<Object[]> aggregateParAnneeNative(
            @Param("vehiculeId") Long vehiculeId,
            @Param("anDebut") int anDebut,
            @Param("anFin") int anFin);

    // ── RAPPORTS CARBURANT : détail des pleins ────────────────────────────────
    @Query("""
            SELECT p FROM PleinCarburant p
            LEFT JOIN FETCH p.vehicule
            LEFT JOIN FETCH p.chauffeur
            WHERE p.fillingDate BETWEEN :debut AND :fin
            AND (:vehiculeId IS NULL OR p.vehicule.id = :vehiculeId)
            ORDER BY p.fillingDate DESC
            """)
    List<PleinCarburant> findDetailPourRapport(
            @Param("vehiculeId") Long vehiculeId,
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    @Query("""
            SELECT COALESCE(SUM(p.quantityLiters * p.pricePerLiter), 0)
            FROM PleinCarburant p
            """)
    BigDecimal sumAllCoutCarburant();

    @Query("""
        SELECT EXTRACT(YEAR FROM p.fillingDate), EXTRACT(MONTH FROM p.fillingDate), COALESCE(SUM(p.quantityLiters * p.pricePerLiter), 0)
        FROM PleinCarburant p
        WHERE p.fillingDate >= :fromDate
        GROUP BY EXTRACT(YEAR FROM p.fillingDate), EXTRACT(MONTH FROM p.fillingDate)
        ORDER BY EXTRACT(YEAR FROM p.fillingDate), EXTRACT(MONTH FROM p.fillingDate)
        """)
    List<Object[]> sumCostByYearMonth(@Param("fromDate") LocalDateTime fromDate);

    List<PleinCarburant> findByMissionIdOrderByFillingDateDesc(Long missionId);

    Page<PleinCarburant> findByMissionId(Long missionId, Pageable pageable);

    @Query("""
        SELECT COALESCE(SUM(p.quantityLiters * p.pricePerLiter), 0)
        FROM PleinCarburant p
        WHERE p.mission.id = :missionId
    """)
    java.math.BigDecimal sumCarburantByMissionId(@Param("missionId") Long missionId);

    @Query("""
        SELECT COALESCE(SUM(COALESCE(p.amountTTC, p.quantityLiters * p.pricePerLiter)), 0)
        FROM PleinCarburant p
        WHERE p.fillingDate BETWEEN :debut AND :fin
    """)
    BigDecimal sumAllByPeriod(
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);

    @Query("""
        SELECT COALESCE(SUM(COALESCE(p.amountTTC, p.quantityLiters * p.pricePerLiter)), 0)
        FROM PleinCarburant p
        WHERE p.chauffeur.id = :chauffeurId
        AND p.fillingDate BETWEEN :debut AND :fin
    """)
    BigDecimal sumByChauffeurAndPeriod(
            @Param("chauffeurId") Long chauffeurId,
            @Param("debut") LocalDateTime debut,
            @Param("fin") LocalDateTime fin);
}