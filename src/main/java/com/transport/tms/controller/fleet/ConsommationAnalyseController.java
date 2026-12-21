package com.transport.tms.controller.fleet;

import com.transport.tms.dto.fleet.rapport.ClassementCamionsConsommationDto;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseRequest;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseResponse;
import com.transport.tms.dto.fleet.rapport.ParametresConsommationDto;
import com.transport.tms.service.fleet.ConsommationAnalyseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/fleet/rapports/consommation")
@RequiredArgsConstructor
public class ConsommationAnalyseController {

    private final ConsommationAnalyseService consommationAnalyseService;

    @PostMapping("/analyser")
    public ResponseEntity<ConsommationAnalyseResponse> analyser(
            @Valid @RequestBody ConsommationAnalyseRequest request) {
        return ResponseEntity.ok(consommationAnalyseService.analyser(request));
    }

    @GetMapping("/classement")
    public ResponseEntity<ClassementCamionsConsommationDto> getClassement(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin) {
        return ResponseEntity.ok(consommationAnalyseService.getClassement(dateDebut, dateFin, null));
    }

    @PostMapping("/classement")
    public ResponseEntity<ClassementCamionsConsommationDto> getClassementAvecSaisies(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateDebut,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFin,
            @RequestBody(required = false) List<ConsommationAnalyseRequest> saisiesManuelles) {
        return ResponseEntity.ok(consommationAnalyseService.getClassement(dateDebut, dateFin, saisiesManuelles));
    }

    @GetMapping("/seuils")
    public ResponseEntity<ParametresConsommationDto> getSeuils() {
        return ResponseEntity.ok(consommationAnalyseService.getParametres());
    }

    @PutMapping("/seuils")
    public ResponseEntity<ParametresConsommationDto> updateSeuils(
            @Valid @RequestBody ParametresConsommationDto dto) {
        return ResponseEntity.ok(consommationAnalyseService.updateParametres(dto));
    }
}
