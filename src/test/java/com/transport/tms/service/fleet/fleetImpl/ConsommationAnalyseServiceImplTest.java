package com.transport.tms.service.fleet.fleetImpl;

import com.transport.tms.domain.entity.fleet.Mission;
import com.transport.tms.domain.entity.fleet.ParametresConsommation;
import com.transport.tms.domain.entity.fleet.PleinCarburant;
import com.transport.tms.domain.entity.fleet.ReleveConsommation;
import com.transport.tms.domain.entity.fleet.Vehicule;
import com.transport.tms.domain.enums.CategorieVehicule;
import com.transport.tms.dto.fleet.rapport.ClassementCamionsConsommationDto;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseRequest;
import com.transport.tms.dto.fleet.rapport.ConsommationAnalyseResponse;
import com.transport.tms.dto.fleet.rapport.ParametresConsommationDto;
import com.transport.tms.exception.InvalidOperationException;
import com.transport.tms.repository.fleet.MissionRepository;
import com.transport.tms.repository.fleet.ParametresConsommationRepository;
import com.transport.tms.repository.fleet.PleinCarburantRepository;
import com.transport.tms.repository.fleet.ReleveConsommationRepository;
import com.transport.tms.repository.fleet.VehiculeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ConsommationAnalyseServiceImplTest {

    @Mock private VehiculeRepository vehiculeRepository;
    @Mock private PleinCarburantRepository pleinCarburantRepository;
    @Mock private MissionRepository missionRepository;
    @Mock private ParametresConsommationRepository parametresRepository;
    @Mock private ReleveConsommationRepository releveRepository;

    @InjectMocks
    private ConsommationAnalyseServiceImpl service;

    private Vehicule tracteur1;
    private Vehicule tracteur2;
    private ParametresConsommation defaultParams;

    @BeforeEach
    void setUp() {
        tracteur1 = Vehicule.builder()
                .id(1L)
                .reference("VH-2026-001")
                .immatriculation("AA-111-AA")
                .marque("Volvo")
                .modele("FH")
                .categorie(CategorieVehicule.TRACTEUR)
                .capaciteReservoir(new BigDecimal("600.00"))
                .actif(true)
                .build();

        tracteur2 = Vehicule.builder()
                .id(2L)
                .reference("VH-2026-002")
                .immatriculation("BB-222-BB")
                .marque("Scania")
                .modele("R450")
                .categorie(CategorieVehicule.TRACTEUR)
                .capaciteReservoir(new BigDecimal("600.00"))
                .actif(true)
                .build();

        defaultParams = ParametresConsommation.builder()
                .id(1L)
                .seuilEcartHistoriquePct(new BigDecimal("10.00"))
                .seuilEcartCategoriePct(new BigDecimal("15.00"))
                .dureeCourteMaxJours(7)
                .verifierCapaciteReservoir(true)
                .build();

        lenient().when(parametresRepository.findFirstByIdEntrepriseIsNullOrderByIdAsc())
                .thenReturn(Optional.of(defaultParams));
        lenient().when(releveRepository.findByVehiculeIdAndDateFinBeforeOrderByDateFinDesc(any(), any()))
                .thenReturn(List.of());
        lenient().when(releveRepository.findByVehiculeIdOrderByDateFinDesc(any()))
                .thenReturn(List.of());
        lenient().when(vehiculeRepository.findByActifTrueOrderByImmatriculationAsc())
                .thenReturn(List.of(tracteur1, tracteur2));
    }

    @Test
    void analyser_refuseCompteurFinInferieurCompteurDebut() {
        ConsommationAnalyseRequest req = ConsommationAnalyseRequest.builder()
                .vehiculeId(1L)
                .dateDebut(LocalDate.of(2026, 12, 1))
                .dateFin(LocalDate.of(2026, 12, 10))
                .compteurDebut(new BigDecimal("150000"))
                .compteurFin(new BigDecimal("149900"))
                .build();

        InvalidOperationException ex = assertThrows(InvalidOperationException.class, () -> service.analyser(req));
        assertTrue(ex.getMessage().contains("compteur de fin"));
        verifyNoInteractions(pleinCarburantRepository);
    }

    @Test
    void analyser_refuseDateFinAnterieureDateDebut() {
        ConsommationAnalyseRequest req = ConsommationAnalyseRequest.builder()
                .vehiculeId(1L)
                .dateDebut(LocalDate.of(2026, 12, 10))
                .dateFin(LocalDate.of(2026, 12, 1))
                .compteurDebut(new BigDecimal("150000"))
                .compteurFin(new BigDecimal("151000"))
                .build();

        assertThrows(InvalidOperationException.class, () -> service.analyser(req));
    }

    @Test
    void analyser_calculNominalExclutAdBlueEtCalculeEcartMissions() {
        LocalDate d1 = LocalDate.of(2026, 12, 1);
        LocalDate d2 = LocalDate.of(2026, 12, 10);

        when(vehiculeRepository.findById(1L)).thenReturn(Optional.of(tracteur1));

        PleinCarburant pleinPrecedent = plein(10L, tracteur1, d1.minusDays(2).atTime(18, 0),
                "DIESEL", "300", "1.70", "510.00", true, null, null);
        PleinCarburant plein1 = plein(11L, tracteur1, d1.plusDays(2).atTime(10, 0),
                "DIESEL", "200.000", "1.70", "340.00", true, null, null);
        PleinCarburant adBlue = plein(12L, tracteur1, d1.plusDays(3).atTime(12, 0),
                "AdBlue", "40.000", "0.90", "36.00", false, null, null);
        PleinCarburant plein2 = plein(13L, tracteur1, d2.atTime(16, 0),
                "DIESEL", "100.000", "1.80", "180.00", true, null, null);

        when(pleinCarburantRepository.findTopByVehiculeIdAndFillingDateLessThanEqualOrderByFillingDateDesc(eq(1L), any()))
                .thenReturn(Optional.of(pleinPrecedent));
        when(pleinCarburantRepository.findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(eq(1L), any(), any()))
                .thenReturn(List.of(plein1, adBlue, plein2));

        Mission m1 = new Mission();
        m1.setId(100L);
        m1.setVehicule(tracteur1);
        m1.setDistancePrevueKm(new BigDecimal("450.00"));
        Mission m2 = new Mission();
        m2.setId(101L);
        m2.setVehicule(tracteur1);
        m2.setDistancePrevueKm(new BigDecimal("450.00"));
        when(missionRepository.findByVehiculeOverlapPeriod(eq(1L), any(), any()))
                .thenReturn(List.of(m1, m2));

        // Peer truck had 29 L/100km on same period (within +15% threshold)
        PleinCarburant peerBefore = plein(20L, tracteur2, d1.minusDays(1).atTime(9, 0),
                "DIESEL", "200", "1.70", "340.00", true, null, null);
        PleinCarburant peerFill = plein(21L, tracteur2, d2.atTime(14, 0),
                "DIESEL", "290", "1.70", "493.00", true, new BigDecimal("200000"), new BigDecimal("201000"));
        when(pleinCarburantRepository.findTopByVehiculeIdAndFillingDateLessThanEqualOrderByFillingDateDesc(eq(2L), any()))
                .thenReturn(Optional.of(peerBefore));
        when(pleinCarburantRepository.findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(eq(2L), any(), any()))
                .thenReturn(List.of(peerFill));
        when(missionRepository.findByVehiculeOverlapPeriod(eq(2L), any(), any()))
                .thenReturn(List.of());

        ConsommationAnalyseResponse res = service.analyser(ConsommationAnalyseRequest.builder()
                .vehiculeId(1L)
                .dateDebut(d1)
                .dateFin(d2)
                .compteurDebut(new BigDecimal("100000"))
                .compteurFin(new BigDecimal("101000"))
                .build());

        assertEquals(new BigDecimal("1000.00"), res.getKmReels());
        assertEquals(new BigDecimal("300.000"), res.getLitresCarburant());
        assertEquals(new BigDecimal("520.00"), res.getCoutTotal());
        assertEquals(new BigDecimal("30.00"), res.getConsoL100());
        assertEquals(2, res.getNbTicketsCarburant());
        assertEquals(1, res.getNbTicketsExclusAdBlue());
        assertEquals(new BigDecimal("40.000"), res.getLitresAdBlueExclus());

        assertEquals(new BigDecimal("900.00"), res.getKmPrevusMissions());
        assertEquals(new BigDecimal("100.00"), res.getEcartKm());
        assertEquals(new BigDecimal("11.11"), res.getEcartKmPct());
        assertEquals("COMPLET", res.getKmPrevusStatut());

        assertEquals("FIABLE", res.getFiabilite());
        assertEquals("NORMAL", res.getStatutGlobal());
        assertTrue(res.getAlertes().isEmpty());
        assertEquals(new BigDecimal("29.00"), res.getMoyenneCategorieL100());
    }

    @Test
    void analyser_periodeCourteIndicative_neDeclenchePasAlerteSurconsommation() {
        LocalDate d1 = LocalDate.of(2026, 12, 10);
        LocalDate d2 = LocalDate.of(2026, 12, 12); // 3 jours (<= 7 jours)

        when(vehiculeRepository.findById(1L)).thenReturn(Optional.of(tracteur1));

        // Précédent plein NON complet => période marquée INDICATIF
        PleinCarburant pleinPrecedentPartiel = plein(10L, tracteur1, d1.minusDays(1).atTime(10, 0),
                "DIESEL", "100", "1.70", "170.00", false, null, null);
        // Consommation très élevée sur 3 jours : 200 L / 400 km = 50 L/100km
        PleinCarburant pleinPeriode = plein(11L, tracteur1, d2.atTime(12, 0),
                "DIESEL", "200", "1.70", "340.00", true, null, null);

        when(pleinCarburantRepository.findTopByVehiculeIdAndFillingDateLessThanEqualOrderByFillingDateDesc(eq(1L), any()))
                .thenReturn(Optional.of(pleinPrecedentPartiel));
        when(pleinCarburantRepository.findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(eq(1L), any(), any()))
                .thenReturn(List.of(pleinPeriode));
        when(missionRepository.findByVehiculeOverlapPeriod(any(), any(), any())).thenReturn(List.of());

        // Historique camion = 30 L/100km (+66.7% > 10%)
        ReleveConsommation hist = ReleveConsommation.builder()
                .vehicule(tracteur1)
                .dateDebut(LocalDate.of(2026, 11, 1))
                .dateFin(LocalDate.of(2026, 11, 30))
                .compteurDebut(new BigDecimal("90000"))
                .compteurFin(new BigDecimal("95000"))
                .litresConsommes(new BigDecimal("1500"))
                .consoL100(new BigDecimal("30.00"))
                .fiabilite("FIABLE")
                .build();
        when(releveRepository.findByVehiculeIdAndDateFinBeforeOrderByDateFinDesc(1L, d1))
                .thenReturn(List.of(hist));

        ConsommationAnalyseResponse res = service.analyser(ConsommationAnalyseRequest.builder()
                .vehiculeId(1L)
                .dateDebut(d1)
                .dateFin(d2)
                .compteurDebut(new BigDecimal("100000"))
                .compteurFin(new BigDecimal("100400"))
                .build());

        assertEquals("INDICATIF", res.getFiabilite());
        assertTrue(res.isPeriodeCourte());
        assertTrue(res.isAlertesSuspenduesPeriodeCourte());
        assertEquals("INDICATIF", res.getStatutGlobal());
        assertEquals("indicatif", res.getStatutLibelle());
        assertTrue(res.getAlertes().isEmpty());
    }

    @Test
    void analyser_declencheAlertesHistoriqueCategorieEtDepassementReservoir() {
        LocalDate d1 = LocalDate.of(2026, 12, 1);
        LocalDate d2 = LocalDate.of(2026, 12, 15); // 15 jours (fiable)

        when(vehiculeRepository.findById(1L)).thenReturn(Optional.of(tracteur1));

        PleinCarburant pleinAvant = plein(10L, tracteur1, d1.minusDays(1).atTime(8, 0),
                "DIESEL", "300", "1.70", "510.00", true, null, null);
        // Ticket de 650 L > 600 L capacité réservoir ! Total 650 L sur 1000 km = 65.00 L/100km
        PleinCarburant ticketGeant = plein(11L, tracteur1, d2.atTime(18, 0),
                "DIESEL", "650", "1.70", "1105.00", true, null, null);

        when(pleinCarburantRepository.findTopByVehiculeIdAndFillingDateLessThanEqualOrderByFillingDateDesc(eq(1L), any()))
                .thenReturn(Optional.of(pleinAvant));
        when(pleinCarburantRepository.findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(eq(1L), any(), any()))
                .thenReturn(List.of(ticketGeant));
        when(missionRepository.findByVehiculeOverlapPeriod(any(), any(), any())).thenReturn(List.of());

        // Historique camion = 30 L/100km
        ReleveConsommation hist = ReleveConsommation.builder()
                .vehicule(tracteur1)
                .dateDebut(LocalDate.of(2026, 11, 1))
                .dateFin(LocalDate.of(2026, 11, 15))
                .compteurDebut(new BigDecimal("90000"))
                .compteurFin(new BigDecimal("91000"))
                .litresConsommes(new BigDecimal("300"))
                .consoL100(new BigDecimal("30.00"))
                .fiabilite("FIABLE")
                .build();
        when(releveRepository.findByVehiculeIdAndDateFinBeforeOrderByDateFinDesc(1L, d1))
                .thenReturn(List.of(hist));

        // Catégorie moyenne = 30 L/100km
        PleinCarburant peerAvant = plein(20L, tracteur2, d1.minusDays(1).atTime(8, 0),
                "DIESEL", "200", "1.70", "340.00", true, null, null);
        PleinCarburant peerFill = plein(21L, tracteur2, d2.atTime(15, 0),
                "DIESEL", "300", "1.70", "510.00", true, new BigDecimal("50000"), new BigDecimal("51000"));
        when(pleinCarburantRepository.findTopByVehiculeIdAndFillingDateLessThanEqualOrderByFillingDateDesc(eq(2L), any()))
                .thenReturn(Optional.of(peerAvant));
        when(pleinCarburantRepository.findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(eq(2L), any(), any()))
                .thenReturn(List.of(peerFill));

        ConsommationAnalyseResponse res = service.analyser(ConsommationAnalyseRequest.builder()
                .vehiculeId(1L)
                .dateDebut(d1)
                .dateFin(d2)
                .compteurDebut(new BigDecimal("100000"))
                .compteurFin(new BigDecimal("101000"))
                .build());

        assertEquals("ANOMALIE_A_VERIFIER", res.getStatutGlobal());
        assertEquals("anomalie à vérifier", res.getStatutLibelle());
        assertEquals(3, res.getAlertes().size());
        assertTrue(res.getAlertes().stream().anyMatch(a -> "DEPASSEMENT_RESERVOIR".equals(a.getCode())));
        assertTrue(res.getAlertes().stream().anyMatch(a -> "ECART_HISTORIQUE".equals(a.getCode())));
        assertTrue(res.getAlertes().stream().anyMatch(a -> "ECART_CATEGORIE".equals(a.getCode())));
    }

    @Test
    void analyser_donneesManquantes_renvoieIncalculable() {
        tracteur1.setCategorie(null);
        tracteur1.setCapaciteReservoir(null);
        when(vehiculeRepository.findById(1L)).thenReturn(Optional.of(tracteur1));
        when(pleinCarburantRepository.findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(eq(1L), any(), any()))
                .thenReturn(List.of());
        when(missionRepository.findByVehiculeOverlapPeriod(eq(1L), any(), any())).thenReturn(List.of());

        ConsommationAnalyseResponse res = service.analyser(ConsommationAnalyseRequest.builder()
                .vehiculeId(1L)
                .dateDebut(LocalDate.of(2026, 12, 1))
                .dateFin(LocalDate.of(2026, 12, 5))
                .compteurDebut(new BigDecimal("100000"))
                .compteurFin(new BigDecimal("100000")) // 0 km
                .build());

        assertNull(res.getConsoL100());
        assertEquals("INCALCULABLE", res.getFiabilite());
        assertEquals("INCALCULABLE", res.getStatutGlobal());
        assertEquals("incalculable", res.getStatutLibelle());
        assertEquals("INCALCULABLE", res.getHistoriqueStatut());
        assertEquals("INCALCULABLE", res.getCategorieStatut());
        assertFalse(res.getDonneesIncalculables().isEmpty());
    }

    @Test
    void getClassement_trieParL100CroissantEtPlaceIncalculablesEnFin() {
        LocalDate d1 = LocalDate.of(2026, 12, 1);
        LocalDate d2 = LocalDate.of(2026, 12, 10);

        Vehicule tracteur3 = Vehicule.builder()
                .id(3L)
                .reference("VH-2026-003")
                .immatriculation("CC-333-CC")
                .categorie(CategorieVehicule.TRACTEUR)
                .actif(true)
                .build();

        when(vehiculeRepository.findByActifTrueOrderByImmatriculationAsc())
                .thenReturn(List.of(tracteur1, tracteur2, tracteur3));

        // tracteur1 = 35 L/100km, tracteur2 = 28 L/100km, tracteur3 = pas de km (incalculable)
        PleinCarburant p1 = plein(1L, tracteur1, d1.plusDays(2).atTime(10, 0),
                "DIESEL", "350", "1.70", "595.00", true, new BigDecimal("10000"), new BigDecimal("11000"));
        PleinCarburant p2 = plein(2L, tracteur2, d1.plusDays(2).atTime(10, 0),
                "DIESEL", "280", "1.70", "476.00", true, new BigDecimal("20000"), new BigDecimal("21000"));
        PleinCarburant p3 = plein(3L, tracteur3, d1.plusDays(2).atTime(10, 0),
                "DIESEL", "150", "1.70", "255.00", true, null, null);

        when(pleinCarburantRepository.findByFillingDateBetweenOrderByFillingDateAsc(any(), any()))
                .thenReturn(List.of(p1, p2, p3));
        when(missionRepository.findAllWithVehiculeOverlapPeriod(any(), any())).thenReturn(List.of());
        when(missionRepository.findByVehiculeOverlapPeriod(any(), any(), any())).thenReturn(List.of());
        when(pleinCarburantRepository.findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(any(), any(), any()))
                .thenReturn(List.of());

        ClassementCamionsConsommationDto classement = service.getClassement(d1, d2, null);

        assertEquals(3, classement.getCamions().size());
        assertEquals(2L, classement.getCamions().get(0).getVehiculeId()); // 28.00 L/100
        assertEquals(1, classement.getCamions().get(0).getRang());
        assertEquals(1L, classement.getCamions().get(1).getVehiculeId()); // 35.00 L/100
        assertEquals(2, classement.getCamions().get(1).getRang());
        assertEquals(3L, classement.getCamions().get(2).getVehiculeId()); // incalculable
        assertNull(classement.getCamions().get(2).getRang());
        assertEquals("incalculable", classement.getCamions().get(2).getStatutLibelle());
    }

    @Test
    void seuilsModifiables_changentDeclenchementAlerte() {
        defaultParams.setSeuilEcartHistoriquePct(new BigDecimal("25.00")); // relevé à +25%
        LocalDate d1 = LocalDate.of(2026, 12, 1);
        LocalDate d2 = LocalDate.of(2026, 12, 15);

        when(vehiculeRepository.findById(1L)).thenReturn(Optional.of(tracteur1));
        PleinCarburant avant = plein(10L, tracteur1, d1.minusDays(1).atTime(8, 0),
                "DIESEL", "200", "1.70", "340.00", true, null, null);
        // 360 L / 1000 km = 36 L/100km (+20% vs 30 L/100km historique => sous le nouveau seuil de +25%)
        PleinCarburant pendant = plein(11L, tracteur1, d2.atTime(15, 0),
                "DIESEL", "360", "1.70", "612.00", true, null, null);

        when(pleinCarburantRepository.findTopByVehiculeIdAndFillingDateLessThanEqualOrderByFillingDateDesc(eq(1L), any()))
                .thenReturn(Optional.of(avant));
        when(pleinCarburantRepository.findByVehiculeIdAndFillingDateBetweenOrderByFillingDateAsc(eq(1L), any(), any()))
                .thenReturn(List.of(pendant));
        when(missionRepository.findByVehiculeOverlapPeriod(any(), any(), any())).thenReturn(List.of());

        ReleveConsommation hist = ReleveConsommation.builder()
                .vehicule(tracteur1)
                .dateDebut(LocalDate.of(2026, 11, 1))
                .dateFin(LocalDate.of(2026, 11, 15))
                .compteurDebut(new BigDecimal("90000"))
                .compteurFin(new BigDecimal("91000"))
                .litresConsommes(new BigDecimal("300"))
                .consoL100(new BigDecimal("30.00"))
                .fiabilite("FIABLE")
                .build();
        when(releveRepository.findByVehiculeIdAndDateFinBeforeOrderByDateFinDesc(1L, d1))
                .thenReturn(List.of(hist));

        ConsommationAnalyseResponse res = service.analyser(ConsommationAnalyseRequest.builder()
                .vehiculeId(1L)
                .dateDebut(d1)
                .dateFin(d2)
                .compteurDebut(new BigDecimal("100000"))
                .compteurFin(new BigDecimal("101000"))
                .build());

        assertEquals(new BigDecimal("20.00"), res.getEcartHistoriquePct());
        assertEquals("NORMAL", res.getStatutGlobal());
        assertTrue(res.getAlertes().isEmpty());
    }

    private PleinCarburant plein(
            Long id, Vehicule v, LocalDateTime date, String fuelType,
            String litres, String pricePerL, String ttc, boolean fullTank,
            BigDecimal kmBefore, BigDecimal kmAfter) {
        PleinCarburant p = new PleinCarburant();
        p.setId(id);
        p.setReference("FUEL-2026-" + id);
        p.setVehicule(v);
        p.setFillingDate(date);
        p.setFuelType(fuelType);
        p.setQuantityLiters(new BigDecimal(litres));
        p.setPricePerLiter(new BigDecimal(pricePerL));
        p.setAmountTTC(new BigDecimal(ttc));
        p.setIsFullTank(fullTank);
        p.setMileageBefore(kmBefore);
        p.setMileageAfter(kmAfter);
        return p;
    }
}
