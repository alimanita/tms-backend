package com.transport.tms.domain.entity.fleet;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "fuel_consumption_settings")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParametresConsommation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "id_entreprise", unique = true)
    private Long idEntreprise;

    @Builder.Default
    @Column(name = "seuil_ecart_historique_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal seuilEcartHistoriquePct = new BigDecimal("10.00");

    @Builder.Default
    @Column(name = "seuil_ecart_categorie_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal seuilEcartCategoriePct = new BigDecimal("15.00");

    @Builder.Default
    @Column(name = "duree_courte_max_jours", nullable = false)
    private Integer dureeCourteMaxJours = 7;

    @Builder.Default
    @Column(name = "verifier_capacite_reservoir", nullable = false)
    private Boolean verifierCapaciteReservoir = true;

    @LastModifiedDate
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
