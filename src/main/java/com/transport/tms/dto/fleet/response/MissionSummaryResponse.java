package com.transport.tms.dto.fleet.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MissionSummaryResponse {
    private BigDecimal totalRevenue;
    private BigDecimal totalNet;
    private BigDecimal totalCost;
    private BigDecimal totalFuel;
    private BigDecimal totalToll;
    private BigDecimal totalOtherExpenses;
    private Long totalCount;
}
