package com.transport.tms.repository.fleet;

import com.transport.tms.domain.entity.fleet.ReleveConsommation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface ReleveConsommationRepository extends JpaRepository<ReleveConsommation, Long> {
    List<ReleveConsommation> findByVehiculeIdAndDateFinBeforeOrderByDateFinDesc(Long vehiculeId, LocalDate beforeDate);
    List<ReleveConsommation> findByVehiculeIdOrderByDateFinDesc(Long vehiculeId);
}
