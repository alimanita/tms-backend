package com.transport.tms.mapper.fleet;


import com.transport.tms.domain.entity.fleet.DepenseMission;
import com.transport.tms.domain.entity.fleet.Mission;
import com.transport.tms.dto.fleet.request.DepenseMissionRequest;
import com.transport.tms.dto.fleet.request.MissionRequest;
import com.transport.tms.dto.fleet.response.DepenseMissionResponse;
import com.transport.tms.dto.fleet.response.MissionResponse;
import org.springframework.stereotype.Component;

@Component
public class MissionMapper {

    public Mission toEntity(MissionRequest request) {
        Mission mission = new Mission();
        mission.setTitle(request.title());
        mission.setClientId(request.clientId());
        mission.setDepartureLocation(request.departureLocation());
        mission.setArrivalLocation(request.arrivalLocation());
        mission.setPlannedDeparture(request.plannedDeparture());
        mission.setPlannedReturn(request.plannedReturn());
        mission.setPurpose(request.purpose());
        mission.setCargoDescription(request.cargoDescription());
        mission.setCargoWeight(request.cargoWeight());
        mission.setNotes(request.notes());
        mission.setDistancePrevueKm(request.distancePrevueKm());
        mission.setRevenue(request.revenue());
        return mission;
    }

    public void updateEntity(Mission mission, MissionRequest request) {
        mission.setTitle(request.title());
        mission.setClientId(request.clientId());
        mission.setDepartureLocation(request.departureLocation());
        mission.setArrivalLocation(request.arrivalLocation());
        mission.setPlannedDeparture(request.plannedDeparture());
        mission.setPlannedReturn(request.plannedReturn());
        mission.setPurpose(request.purpose());
        mission.setCargoDescription(request.cargoDescription());
        mission.setCargoWeight(request.cargoWeight());
        mission.setNotes(request.notes());
        mission.setDistancePrevueKm(request.distancePrevueKm());
        mission.setRevenue(request.revenue());
    }

    public MissionResponse toResponse(Mission mission) {
        java.util.List<com.transport.tms.dto.fleet.response.ChauffeurSlotResponse> chauffeurSlots = new java.util.ArrayList<>();
        if (mission.getChauffeurSlots() != null && !mission.getChauffeurSlots().isEmpty()) {
            for (com.transport.tms.domain.entity.fleet.MissionChauffeurSlot slot : mission.getChauffeurSlots()) {
                com.transport.tms.domain.entity.fleet.Chauffeur c = slot.getChauffeur();
                chauffeurSlots.add(new com.transport.tms.dto.fleet.response.ChauffeurSlotResponse(
                        c.getId(),
                        c.getNom() + " " + c.getPrenom(),
                        slot.getHeureDebut(),
                        slot.getHeureFin()
                ));
            }
        }

        String letterUrl = null;
        if (mission.getLetterMissionPath() != null && !mission.getLetterMissionPath().isBlank()) {
            letterUrl = org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath()
                    .path("/api/v1/fleet/missions/")
                    .path(mission.getId().toString())
                    .path("/letter")
                    .toUriString();
        }

        String cmrUrl = null;
        if (mission.getCmrPath() != null && !mission.getCmrPath().isBlank()) {
            try {
                cmrUrl = org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath()
                        .path("/api/v1/fleet/missions/")
                        .path(mission.getId().toString())
                        .path("/cmr")
                        .toUriString();
            } catch (Exception e) {
                cmrUrl = "/api/v1/fleet/missions/" + mission.getId() + "/cmr";
            }
        }

        return new MissionResponse(
                mission.getId(),
                mission.getReference(),
                mission.getTitle(),
                mission.getClientId(),
                mission.getVehicule() != null ? mission.getVehicule().getId() : null,
                mission.getVehicule() != null ? mission.getVehicule().getReference() : null,
                mission.getVehicule() != null ? mission.getVehicule().getImmatriculation() : null,
                chauffeurSlots,
                mission.getModeExecution() != null ? mission.getModeExecution().name() : null,
                mission.getPartenaire() != null ? mission.getPartenaire().getId() : null,
                mission.getPartenaire() != null ? mission.getPartenaire().getNom() : null,
                mission.getTauxCommission(),
                mission.getMontantCommission(),
                mission.getMontantReversePartenaire(),
                mission.getExterneCamion(),
                mission.getExterneChauffeur(),
                mission.getStatutSousTraitance() != null ? mission.getStatutSousTraitance().name() : null,
                mission.getStatut(),
                mission.getDepartureLocation(),
                mission.getArrivalLocation(),
                mission.getPlannedDeparture(),
                mission.getPlannedReturn(),
                mission.getActualDeparture(),
                mission.getActualReturn(),
                mission.getPurpose(),
                mission.getCargoDescription(),
                mission.getCargoWeight(),
                mission.getMileageAtDeparture(),
                mission.getMileageAtReturn(),
                mission.getDistancePrevueKm(),
                mission.getTotalKm(),
                mission.getFuelCost(),
                mission.getTollCost(),
                mission.getOtherExpenses(),
                mission.getTotalCost(),
                mission.getRevenue(),
                mission.getInvoiceId(),
                mission.getNotes(),
                mission.getApprovedBy(),
                mission.getApprovedAt(),
                mission.getCreatedAt(),
                mission.getUpdatedAt(),
                letterUrl,
                cmrUrl
        );
    }

    // ── Dépenses ──────────────────────────────────────────────

    public DepenseMission toDepenseEntity(DepenseMissionRequest request) {
        DepenseMission depense = new DepenseMission();
        depense.setExpenseType(request.expenseType());
        depense.setMontant(request.montant());
        depense.setCurrency(request.currency() != null ? request.currency() : "TND");
        depense.setExpenseDate(request.expenseDate());
        depense.setDescription(request.description());
        depense.setReceiptPath(request.receiptPath());
        depense.setIsReimbursable(request.isReimbursable() != null
                ? request.isReimbursable()
                : true);
        
        // Champs TVA
        depense.setAmountHT(request.amountHT());
        depense.setTvaRate(request.tvaRate());
        depense.setTvaAmount(request.tvaAmount());
        depense.setIsTvaRecoverable(request.isTvaRecoverable() != null ? request.isTvaRecoverable() : false);
        
        return depense;
    }

    public DepenseMissionResponse toDepenseResponse(DepenseMission depense) {
        return new DepenseMissionResponse(
                depense.getId(),
                depense.getMission().getId(),
                depense.getMission().getReference(),
                depense.getExpenseType(),
                depense.getMontant(),
                depense.getCurrency(),
                depense.getExpenseDate(),
                depense.getDescription(),
                depense.getReceiptPath(),
                depense.getIsReimbursable(),
                depense.getAmountHT(),
                depense.getTvaRate(),
                depense.getTvaAmount(),
                depense.getIsTvaRecoverable(),
                depense.getCreatedAt()
        );
    }
}