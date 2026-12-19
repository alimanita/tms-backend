package com.transport.tms.controller.api.fleet;

import com.transport.tms.dto.fleet.request.MissionClotureRequest;
import jakarta.validation.Valid;
import com.transport.tms.dto.fleet.request.DepenseMissionRequest;
import com.transport.tms.dto.fleet.request.MissionRequest;
import com.transport.tms.dto.fleet.response.DepenseMissionResponse;
import com.transport.tms.dto.fleet.response.MissionResponse;
import com.transport.tms.dto.fleet.response.MissionSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RequestMapping("api/v1/fleet/missions")
public interface MissionApi {

    @GetMapping
    ResponseEntity<Page<MissionResponse>> findAll(
            Pageable pageable,
            @RequestParam(required = false) com.transport.tms.domain.entity.fleet.Mission.StatutMission statut,
            @RequestParam(required = false) String modeExecution,
            @RequestParam(required = false) List<Long> chauffeurIds,
            @RequestParam(required = false) List<Long> vehiculeIds,
            @RequestParam(required = false) String dateDebut,
            @RequestParam(required = false) String dateFin,
            @RequestParam(required = false) String search
    );

    @GetMapping("/summary")
    ResponseEntity<MissionSummaryResponse> getSummary(
            @RequestParam(required = false) com.transport.tms.domain.entity.fleet.Mission.StatutMission statut,
            @RequestParam(required = false) String modeExecution,
            @RequestParam(required = false) List<Long> chauffeurIds,
            @RequestParam(required = false) List<Long> vehiculeIds,
            @RequestParam(required = false) String dateDebut,
            @RequestParam(required = false) String dateFin,
            @RequestParam(required = false) String search
    );

    @GetMapping("/{id}")
    ResponseEntity<MissionResponse> findById(@PathVariable Long id);

    @PostMapping(consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<MissionResponse> create(
        @RequestPart("mission") @Valid MissionRequest request,
        @RequestPart(value = "letter", required = false) org.springframework.web.multipart.MultipartFile letter,
        @RequestPart(value = "cmr", required = false) org.springframework.web.multipart.MultipartFile cmr);

    @PutMapping(value = "/{id}", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<MissionResponse> update(@PathVariable Long id,
                                           @RequestPart("mission") @Valid MissionRequest request,
                                           @RequestPart(value = "letter", required = false) org.springframework.web.multipart.MultipartFile letter,
                                           @RequestPart(value = "cmr", required = false) org.springframework.web.multipart.MultipartFile cmr);

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable Long id);

    @GetMapping("/{id}/letter")
    ResponseEntity<org.springframework.core.io.Resource> downloadLetter(@PathVariable Long id);

    @PostMapping(value = "/{id}/letter", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<MissionResponse> uploadLetter(@PathVariable Long id, @RequestPart("file") org.springframework.web.multipart.MultipartFile file);

    @GetMapping("/{id}/cmr")
    ResponseEntity<org.springframework.core.io.Resource> downloadCmr(@PathVariable Long id);

    @PostMapping(value = "/{id}/cmr", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<MissionResponse> uploadCmr(@PathVariable Long id, @RequestPart("file") org.springframework.web.multipart.MultipartFile file);

/*    @PatchMapping("/{id}/soumettre")
    ResponseEntity<MissionResponse> soumettre(@PathVariable Long id);

    @PatchMapping("/{id}/approuver")
    ResponseEntity<MissionResponse> approuver(@PathVariable Long id);

    @PatchMapping("/{id}/rejeter")
    ResponseEntity<MissionResponse> rejeter(@PathVariable Long id,
                                          @RequestParam String motif);

 */

    @PatchMapping("/{id}/demarrer")
    ResponseEntity<MissionResponse> demarrer(@PathVariable Long id,
                                             @RequestParam(required = false) java.math.BigDecimal mileageAtDeparture);

    @PatchMapping("/{id}/cloturer")
    ResponseEntity<MissionResponse> cloturer(@PathVariable Long id,
                                             @RequestParam(required = false) java.math.BigDecimal mileageAtReturn);

    @PatchMapping("/{id}/annuler")
    ResponseEntity<MissionResponse> annuler(@PathVariable Long id,
                                            @RequestParam String motif);

    @PostMapping(value = "/{id}/depenses", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<DepenseMissionResponse> addDepense(@PathVariable Long id,
                                                      @RequestPart("depense") @Valid DepenseMissionRequest request,
                                                      @RequestPart(value = "receipt", required = false) org.springframework.web.multipart.MultipartFile receipt);

    @GetMapping("/{id}/depenses")
    ResponseEntity<List<DepenseMissionResponse>> findDepenses(@PathVariable Long id);

    @DeleteMapping("/{id}/depenses/{depenseId}")
    ResponseEntity<Void> removeDepense(@PathVariable Long id, @PathVariable Long depenseId);

    @GetMapping("/{id}/depenses/{depenseId}/receipt")
    ResponseEntity<org.springframework.core.io.Resource> downloadDepenseReceipt(@PathVariable Long id, @PathVariable Long depenseId);

    @GetMapping("/vehicule/{vehiculeId}")
    ResponseEntity<List<MissionResponse>> findByVehicule(@PathVariable Long vehiculeId);

    @GetMapping("/chauffeur/{chauffeurId}")
    ResponseEntity<List<MissionResponse>> findByChauffeur(@PathVariable Long chauffeurId);

    @GetMapping("/en-cours")
    ResponseEntity<List<MissionResponse>> findEnCours();
    @GetMapping("/mes-missions")
    ResponseEntity<List<MissionResponse>> findMesMissions();

    @GetMapping("/depenses/tolls")
    ResponseEntity<Page<DepenseMissionResponse>> findAllTolls(Pageable pageable);

    @PostMapping(value = "/extract-ai", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<com.transport.tms.dto.fleet.response.OcrMissionResult> extractMissionData(
            @RequestPart("file") org.springframework.web.multipart.MultipartFile file);
}