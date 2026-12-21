package com.transport.tms.repository.fleet;

import com.transport.tms.domain.entity.fleet.ParametresConsommation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ParametresConsommationRepository extends JpaRepository<ParametresConsommation, Long> {
    Optional<ParametresConsommation> findByIdEntreprise(Long idEntreprise);
    Optional<ParametresConsommation> findFirstByIdEntrepriseIsNullOrderByIdAsc();
}
