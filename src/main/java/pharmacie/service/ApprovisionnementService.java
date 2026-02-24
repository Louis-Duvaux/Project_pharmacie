package pharmacie.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;
import pharmacie.dao.FournisseurRepository;
import pharmacie.dao.MedicamentRepository;
import pharmacie.entity.Categorie;
import pharmacie.entity.Fournisseur;
import pharmacie.entity.Medicament;

@Slf4j
@Service
public class ApprovisionnementService {

    private final MedicamentRepository medicamentDao;
    private final FournisseurRepository fournisseurDao;
    private final JavaMailSender mailSender;

    @Value("${app.mail.from}")
    private String mailFrom;

    public ApprovisionnementService(MedicamentRepository medicamentDao,
                                     FournisseurRepository fournisseurDao,
                                     JavaMailSender mailSender) {
        this.medicamentDao = medicamentDao;
        this.fournisseurDao = fournisseurDao;
        this.mailSender = mailSender;
    }

    /**
     * Trouve les médicaments à réapprovisionner (unitesEnStock < niveauDeReappro).
     * 
     * @return la liste des médicaments à réapprovisionner
     */
    @Transactional(readOnly = true)
    public List<Medicament> trouverMedicamentsAReapprovisionner() {
        List<Medicament> tous = medicamentDao.findAll();
        return tous.stream()
                .filter(m -> m.getUnitesEnStock() < m.getNiveauDeReappro())
                .collect(Collectors.toList());
    }

    /**
     * Lance le processus de réapprovisionnement :
     * 1. Détermine les médicaments à réapprovisionner
     * 2. Envoie un mail personnalisé à chaque fournisseur concerné
     * 
     * @return un résumé des mails envoyés (nombre de fournisseurs contactés, médicaments concernés)
     */
    @Transactional(readOnly = true)
    public Map<String, Object> lancerReapprovisionnement() {
        // 1. Trouver les médicaments à réapprovisionner
        List<Medicament> medicamentsAReappro = trouverMedicamentsAReapprovisionner();

        if (medicamentsAReappro.isEmpty()) {
            log.info("Aucun médicament à réapprovisionner.");
            Map<String, Object> result = new HashMap<>();
            result.put("message", "Aucun médicament à réapprovisionner");
            result.put("medicamentsAReapprovisionner", 0);
            result.put("fournisseursContactes", 0);
            return result;
        }

        // 2. Regrouper les médicaments par catégorie
        Map<Categorie, List<Medicament>> parCategorie = medicamentsAReappro.stream()
                .collect(Collectors.groupingBy(Medicament::getCategorie));

        // 3. Trouver les codes des catégories concernées
        List<Integer> codesCategoriesConcernees = parCategorie.keySet().stream()
                .map(Categorie::getCode)
                .collect(Collectors.toList());

        // 4. Trouver les fournisseurs qui fournissent ces catégories
        List<Fournisseur> fournisseurs = fournisseurDao.findByCategoryCodes(codesCategoriesConcernees);

        // 5. Pour chaque fournisseur, construire et envoyer le mail
        int mailsEnvoyes = 0;
        List<Map<String, Object>> detailsMails = new ArrayList<>();

        for (Fournisseur fournisseur : fournisseurs) {
            // Filtrer les catégories que ce fournisseur peut fournir ET qui ont des médicaments à réapprovisionner
            Map<Categorie, List<Medicament>> categoriesPourFournisseur = new LinkedHashMap<>();
            for (Categorie cat : fournisseur.getCategories()) {
                if (parCategorie.containsKey(cat)) {
                    categoriesPourFournisseur.put(cat, parCategorie.get(cat));
                }
            }

            if (!categoriesPourFournisseur.isEmpty()) {
                String sujet = "Demande de devis de réapprovisionnement - Pharmacie";
                String contenu = construireContenuMail(fournisseur, categoriesPourFournisseur);

                try {
                    envoyerMail(fournisseur.getEmail(), sujet, contenu);
                    mailsEnvoyes++;
                    log.info("Mail envoyé à {} ({})", fournisseur.getNom(), fournisseur.getEmail());

                    Map<String, Object> detailMail = new HashMap<>();
                    detailMail.put("fournisseur", fournisseur.getNom());
                    detailMail.put("email", fournisseur.getEmail());
                    detailMail.put("categoriesConcernees", categoriesPourFournisseur.keySet().stream()
                            .map(Categorie::getLibelle).collect(Collectors.toList()));
                    detailMail.put("statut", "envoyé");
                    detailsMails.add(detailMail);
                } catch (Exception e) {
                    log.error("Erreur lors de l'envoi du mail à {} : {}", fournisseur.getNom(), e.getMessage());
                    Map<String, Object> detailMail = new HashMap<>();
                    detailMail.put("fournisseur", fournisseur.getNom());
                    detailMail.put("email", fournisseur.getEmail());
                    detailMail.put("statut", "erreur");
                    detailMail.put("erreur", e.getMessage());
                    detailsMails.add(detailMail);
                }
            }
        }

        // 6. Construire le résultat
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("message", "Processus de réapprovisionnement terminé");
        result.put("medicamentsAReapprovisionner", medicamentsAReappro.size());
        result.put("fournisseursContactes", mailsEnvoyes);
        result.put("detailsMedicaments", medicamentsAReappro.stream().map(m -> {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("nom", m.getNom());
            detail.put("categorie", m.getCategorie().getLibelle());
            detail.put("unitesEnStock", m.getUnitesEnStock());
            detail.put("niveauDeReappro", m.getNiveauDeReappro());
            return detail;
        }).collect(Collectors.toList()));
        result.put("detailsMails", detailsMails);

        return result;
    }

    /**
     * Construit le contenu du mail pour un fournisseur.
     */
    private String construireContenuMail(Fournisseur fournisseur, Map<Categorie, List<Medicament>> categoriesMedicaments) {
        StringBuilder sb = new StringBuilder();
        sb.append("Bonjour ").append(fournisseur.getNom()).append(",\n\n");
        sb.append("Nous souhaitons vous solliciter pour un réapprovisionnement de médicaments.\n");
        sb.append("Veuillez nous transmettre un devis pour les médicaments suivants :\n\n");

        for (Map.Entry<Categorie, List<Medicament>> entry : categoriesMedicaments.entrySet()) {
            Categorie categorie = entry.getKey();
            List<Medicament> medicaments = entry.getValue();

            sb.append("=== ").append(categorie.getLibelle()).append(" ===\n");
            for (Medicament med : medicaments) {
                sb.append(String.format("  - %s (Stock actuel: %d, Niveau de réappro: %d, Quantité/unité: %s)\n",
                        med.getNom(), med.getUnitesEnStock(), med.getNiveauDeReappro(), med.getQuantiteParUnite()));
            }
            sb.append("\n");
        }

        sb.append("Merci de nous transmettre votre devis dans les meilleurs délais.\n\n");
        sb.append("Cordialement,\n");
        sb.append("La Pharmacie");

        return sb.toString();
    }

    /**
     * Vérifie automatiquement le stock au démarrage de l'application.
     * Si des médicaments nécessitent un réapprovisionnement, envoie les mails.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void verifierStockAuDemarrage() {
        log.info("=== Vérification automatique du stock au démarrage ===");
        try {
            List<Medicament> medicamentsAReappro = trouverMedicamentsAReapprovisionner();
            if (!medicamentsAReappro.isEmpty()) {
                log.info("{} médicament(s) nécessitent un réapprovisionnement, envoi des mails...", medicamentsAReappro.size());
                lancerReapprovisionnement();
            } else {
                log.info("Aucun médicament à réapprovisionner au démarrage.");
            }
        } catch (Exception e) {
            log.error("Erreur lors de la vérification automatique du stock : {}", e.getMessage());
        }
    }

    /**
     * Vérification périodique du stock (toutes les 6 heures par défaut).
     * Configurable via la propriété app.reappro.cron
     */
    @Scheduled(cron = "${app.reappro.cron:0 0 */6 * * *}")
    public void verifierStockPeriodique() {
        log.info("=== Vérification périodique du stock ===");
        try {
            List<Medicament> medicamentsAReappro = trouverMedicamentsAReapprovisionner();
            if (!medicamentsAReappro.isEmpty()) {
                log.info("{} médicament(s) nécessitent un réapprovisionnement, envoi des mails...", medicamentsAReappro.size());
                lancerReapprovisionnement();
            } else {
                log.info("Aucun médicament à réapprovisionner.");
            }
        } catch (Exception e) {
            log.error("Erreur lors de la vérification périodique du stock : {}", e.getMessage());
        }
    }

    /**
     * Envoie un mail simple.
     */
    private void envoyerMail(String to, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        mailSender.send(message);
    }
}
