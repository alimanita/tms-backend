package com.transport.tms.dto.fleet.rapport;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClassementCamionsConsommationDto {

    private LocalDate dateDebut;
    private LocalDate dateFin;
    private long dureeJours;
    private ParametresConsommationDto seuilsAppliques;

    @Builder.Default
    private List<LigneCamionConsommationDto> camions = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LigneCamionConsommationDto {
        private Integer rang; // null si incalculable
        private Long vehiculeId;
        private String reference;
        private String immatriculation;
        private String marque;
        private String modele;
        private String categorie;
        private BigDecimal capaciteReservoir;

        private BigDecimal kmReels;
        private BigDecimal litresCarburant;
        private BigDecimal coutTotal;
        private BigDecimal consoL100;
        private BigDecimal kmPrevusMissions;
        private BigDecimal ecartKm;

        private BigDecimal moyenneCategorieL100;
        private BigDecimal ecartCategoriePct;

        private String fiabilite;
        private String statutGlobal;
        private String statutLibelle;
        private String sourceKm; // SAISI | RELEVE | TICKETS | MISSIONS | INDISPONIBLE
        @Builder.Default
        private List<String> alertesMessages = new ArrayList<>();
    }
}
