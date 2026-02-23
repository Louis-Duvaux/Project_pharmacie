package pharmacie.rest;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.extern.slf4j.Slf4j;
import pharmacie.entity.Medicament;
import pharmacie.service.ApprovisionnementService;

@Slf4j
@RestController
@RequestMapping("/api/approvisionnement")
public class ApprovisionnementController {

    private final ApprovisionnementService approvisionnementService;

    public ApprovisionnementController(ApprovisionnementService approvisionnementService) {
        this.approvisionnementService = approvisionnementService;
    }

    /**
     * Endpoint pour consulter les médicaments à réapprovisionner.
     * GET /api/approvisionnement/medicaments
     */
    @GetMapping("/medicaments")
    public ResponseEntity<List<Map<String, Object>>> medicamentsAReapprovisionner() {
        List<Medicament> medicaments = approvisionnementService.trouverMedicamentsAReapprovisionner();
        List<Map<String, Object>> result = medicaments.stream().map(m -> {
            Map<String, Object> detail = new java.util.LinkedHashMap<>();
            detail.put("reference", m.getReference());
            detail.put("nom", m.getNom());
            detail.put("categorie", m.getCategorie().getLibelle());
            detail.put("unitesEnStock", m.getUnitesEnStock());
            detail.put("niveauDeReappro", m.getNiveauDeReappro());
            detail.put("quantiteParUnite", m.getQuantiteParUnite());
            return detail;
        }).collect(Collectors.toList());
        return ResponseEntity.ok(result);
    }

    /**
     * Endpoint pour lancer le processus de réapprovisionnement.
     * Envoie les mails aux fournisseurs.
     * POST /api/approvisionnement/lancer
     */
    @PostMapping("/lancer")
    public ResponseEntity<Map<String, Object>> lancerReapprovisionnement() {
        log.info("Lancement du processus de réapprovisionnement...");
        Map<String, Object> result = approvisionnementService.lancerReapprovisionnement();
        return ResponseEntity.ok(result);
    }
}
