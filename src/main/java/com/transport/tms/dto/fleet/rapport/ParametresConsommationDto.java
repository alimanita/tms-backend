package com.transport.tms.dto.fleet.rapport;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ParametresConsommationDto {

    @NotNull
    @DecimalMin(value = "0.0")
    private BigDecimal seuilEcartHistoriquePct;

    @NotNull
    @DecimalMin(value = "0.0")
    private BigDecimal seuilEcartCategoriePct;

    @NotNull
    @Min(1)
    private Integer dureeCourteMaxJours;

    @NotNull
    private Boolean verifierCapaciteReservoir;
}
