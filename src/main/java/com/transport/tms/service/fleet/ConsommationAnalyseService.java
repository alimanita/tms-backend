package com.transport.tms.service.fleet;

import com.transport.tms.dto.fleet.rapport.ClassementCamionsConsommationDto;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseRequest;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseResponse;
import com.transport.tms.dto.fleet.rapport.ParametresConsommationDto;

import java.time.LocalDate;
import java.util.List;

public interface ConsommationAnalyseService {

    ConsommationAnalyseResponse analyser(ConsommationAnalyseRequest request);

    ClassementCamionsConsommationDto getClassement(
            LocalDate dateDebut,
            LocalDate dateFin,
            List<ConsommationAnalyseRequest> saisiesManuelles);

    ParametresConsommationDto getParametres();

    ParametresConsommationDto updateParametres(ParametresConsommationDto dto);
}
