package com.transport.tms.domain.entity.fleet;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "fuel_period_reading", indexes = {
        @Index(name = "idx_fuel_reading_vehicle_dates", columnList = "vehicle_id, date_debut, date_fin")
})
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReleveConsommation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicule vehicule;

    @Column(name = "date_debut", nullable = false)
    private LocalDate dateDebut;

    @Column(name = "date_fin", nullable = false)
    private LocalDate dateFin;

    @Column(name = "compteur_debut", nullable = false, precision = 12, scale = 2)
    private BigDecimal compteurDebut;

    @Column(name = "compteur_fin", nullable = false, precision = 12, scale = 2)
    private BigDecimal compteurFin;

    @Column(name = "litres_consommes", precision = 12, scale = 3)
    private BigDecimal litresConsommes;

    @Column(name = "conso_l100", precision = 8, scale = 2)
    private BigDecimal consoL100;

    @Column(name = "fiabilite", length = 20)
    private String fiabilite;

    @CreatedBy
    @Column(name = "created_by", updatable = false)
    private Long createdBy;

    @CreatedDate
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
