package com.transport.tms.service.fleet;

import com.transport.tms.dto.fleet.request.DepenseMissionRequest;
import com.transport.tms.dto.fleet.request.MissionRequest;
import com.transport.tms.dto.fleet.response.DepenseMissionResponse;
import com.transport.tms.dto.fleet.response.MissionResponse;
import com.transport.tms.dto.fleet.response.MissionSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface MissionService {
    MissionResponse create(MissionRequest request, org.springframework.web.multipart.MultipartFile letter);
    MissionResponse create(MissionRequest request, org.springframework.web.multipart.MultipartFile letter, org.springframework.web.multipart.MultipartFile cmr);
    MissionResponse update(Long id, MissionRequest request, org.springframework.web.multipart.MultipartFile letter);
    MissionResponse update(Long id, MissionRequest request, org.springframework.web.multipart.MultipartFile letter, org.springframework.web.multipart.MultipartFile cmr);
    void delete(Long id);
    MissionResponse uploadLetter(Long id, org.springframework.web.multipart.MultipartFile file);
    org.springframework.core.io.Resource getLetterMission(Long id);
    MissionResponse uploadCmr(Long id, org.springframework.web.multipart.MultipartFile file);
    org.springframework.core.io.Resource getCmr(Long id);
    MissionResponse findById(Long id);
    Page<MissionResponse> findAll(
            Pageable pageable,
            com.transport.tms.domain.entity.fleet.Mission.StatutMission statut,
            String modeExecution,
            List<Long> chauffeurIds,
            List<Long> vehiculeIds,
            String dateDebut,
            String dateFin,
            String search
    );
    MissionSummaryResponse getSummary(
            com.transport.tms.domain.entity.fleet.Mission.StatutMission statut,
            String modeExecution,
            List<Long> chauffeurIds,
            List<Long> vehiculeIds,
            String dateDebut,
            String dateFin,
            String search
    );
    List<MissionResponse> findByVehicule(Long vehiculeId);
    List<MissionResponse> findByChauffeur(Long chauffeurId);
    List<MissionResponse> findEnCours();
    List<MissionResponse> findEnAttenteApprobation();
   // MissionResponse soumettre(Long id);
    //MissionResponse approuver(Long id);
    //MissionResponse rejeter(Long id, String motif);
    MissionResponse demarrer(Long id, java.math.BigDecimal mileageAtDeparture);
    MissionResponse cloturer(Long id, java.math.BigDecimal mileageAtReturn);
    MissionResponse annuler(Long id, String motif);
    DepenseMissionResponse addDepense(Long id, DepenseMissionRequest request, org.springframework.web.multipart.MultipartFile receipt);
    List<DepenseMissionResponse> findDepenses(Long id);
    void removeDepense(Long id, Long depenseId);
    org.springframework.core.io.Resource getDepenseReceipt(Long id, Long depenseId);
    List<MissionResponse> findMesMissions();
    Page<DepenseMissionResponse> findAllTolls(Pageable pageable);
}