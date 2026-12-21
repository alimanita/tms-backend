package com.transport.tms.dto.fleet.rapport;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConsommationAnalyseRequest {

    @NotNull(message = "Le véhicule est obligatoire")
    private Long vehiculeId;

    @NotNull(message = "La date de début est obligatoire")
    private LocalDate dateDebut;

    @NotNull(message = "La date de fin est obligatoire")
    private LocalDate dateFin;

    @NotNull(message = "Le compteur de début est obligatoire")
    @DecimalMin(value = "0.0", message = "Le compteur de début doit être positif")
    private BigDecimal compteurDebut;

    @NotNull(message = "Le compteur de fin est obligatoire")
    @DecimalMin(value = "0.0", message = "Le compteur de fin doit être positif")
    private BigDecimal compteurFin;

    private Boolean sauvegarderReleve;
}
