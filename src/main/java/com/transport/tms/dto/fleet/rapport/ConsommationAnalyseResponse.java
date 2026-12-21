package com.transport.tms.dto.fleet.rapport;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConsommationAnalyseResponse {

    private Long vehiculeId;
    private String vehiculeReference;
    private String immatriculation;
    private String marque;
    private String modele;
    private String categorie;
    private BigDecimal capaciteReservoir;

    private LocalDate dateDebut;
    private LocalDate dateFin;
    private long dureeJours;

    private BigDecimal compteurDebut;
    private BigDecimal compteurFin;
    private BigDecimal kmReels;

    // Carburant (hors AdBlue)
    private BigDecimal litresCarburant;
    private BigDecimal coutTotal;
    private BigDecimal consoL100; // null => incalculable
    private int nbTicketsCarburant;
    private int nbTicketsExclusAdBlue;
    private BigDecimal litresAdBlueExclus;

    // Missions
    private int nbMissions;
    private int nbMissionsAvecKmPrevus;
    private BigDecimal kmPrevusMissions; // null => incalculable
    private BigDecimal ecartKm;          // kmReels - kmPrevusMissions
    private BigDecimal ecartKmPct;
    private String kmPrevusStatut;       // COMPLET | PARTIEL | AUCUNE_MISSION | INCALCULABLE

    // Fiabilité
    private String fiabilite;            // FIABLE | INDICATIF | INCALCULABLE
    private String fiabiliteRaison;
    private boolean debutPleinComplet;
    private boolean finPleinComplet;
    private boolean periodeCourte;
    private boolean alertesSuspenduesPeriodeCourte;

    // Comparaison historique du camion
    private BigDecimal moyenneHistoriqueL100;
    private BigDecimal ecartHistoriquePct;
    private String historiqueStatut;     // CALCULABLE | INCALCULABLE
    @Builder.Default
    private List<PeriodeHistoriqueDto> periodesPrecedentes = new ArrayList<>();

    // Comparaison catégorie
    private BigDecimal moyenneCategorieL100;
    private BigDecimal ecartCategoriePct;
    private int nbCamionsCategorieCompares;
    private String categorieStatut;      // CALCULABLE | INCALCULABLE

    // Alertes & statut global
    private String statutGlobal;         // NORMAL | INDICATIF | ANOMALIE_A_VERIFIER | INCALCULABLE
    private String statutLibelle;        // "normal" | "indicatif" | "anomalie à vérifier" | "incalculable"
    @Builder.Default
    private List<AlerteConsommationDto> alertes = new ArrayList<>();
    @Builder.Default
    private List<String> donneesIncalculables = new ArrayList<>();

    // Détail tickets
    @Builder.Default
    private List<TicketConsommationDto> tickets = new ArrayList<>();

    // Seuils appliqués
    private ParametresConsommationDto seuilsAppliques;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PeriodeHistoriqueDto {
        private String libelle;
        private LocalDate dateDebut;
        private LocalDate dateFin;
        private BigDecimal kmReels;
        private BigDecimal litres;
        private BigDecimal cout;
        private BigDecimal consoL100;
        private String fiabilite;
        private String source; // RELEVE_SAISI | TICKETS_MISSIONS
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AlerteConsommationDto {
        private String code;       // ECART_HISTORIQUE | ECART_CATEGORIE | DEPASSEMENT_RESERVOIR
        private String libelle;    // "anomalie à vérifier"
        private String message;
        private BigDecimal valeurConstatee;
        private BigDecimal seuilReference;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TicketConsommationDto {
        private Long id;
        private String reference;
        private LocalDateTime fillingDate;
        private String fuelType;
        private BigDecimal quantityLiters;
        private BigDecimal pricePerLiter;
        private BigDecimal montantTotal;
        private Boolean isFullTank;
        private BigDecimal mileageBefore;
        private BigDecimal mileageAfter;
        private boolean excluAdBlue;
        private boolean depasseReservoir;
    }
}
