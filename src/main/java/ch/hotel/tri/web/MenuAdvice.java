package ch.hotel.tri.web;

import ch.hotel.tri.document.Document;
import ch.hotel.tri.document.DocumentRepository;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Données des onglets du haut, ajoutées à chaque page : nombre de documents pas encore ouverts. */
@ControllerAdvice(annotations = org.springframework.stereotype.Controller.class)
public class MenuAdvice {

    private final DocumentRepository documents;
    private final String grafana;
    private final boolean verrou;
    private final ch.hotel.tri.supervision.Alertes alertes;

    public MenuAdvice(DocumentRepository documents,
                      @org.springframework.beans.factory.annotation.Value("${tri.grafana.navigateur}") String grafana,
                      @org.springframework.beans.factory.annotation.Value("${tri.administration.verrou:true}") boolean verrou,
                      ch.hotel.tri.supervision.Alertes alertes) {
        this.documents = documents;
        this.alertes = alertes;
        this.verrou = verrou;
        this.grafana = grafana.replaceAll("/+$", "");
    }

    @ModelAttribute
    public void menu(Model m, jakarta.servlet.http.HttpServletRequest req) {
        boolean ouverte = !verrou || ch.hotel.tri.securite.VerrouAdministration.ouverte(req.getSession(false));
        m.addAttribute("administrationOuverte", ouverte);
        // nombre d'alertes déclenchées, dans la barre de gauche (lu au plus toutes les 20 s, seulement si elle est ouverte)
        m.addAttribute("alertesDeclenchees", ouverte ? alertes.bilan().declenchees() : 0);
        var n = documents.nonOuverts();
        m.addAttribute("nonOuvertsFactures", n.get(Document.FACTURE));
        m.addAttribute("nonOuvertsOffres", n.get(Document.OFFRE));
        m.addAttribute("nonOuvertsCourrier", n.get(Document.COURRIER));
        m.addAttribute("nonOuvertsATrier", n.get(Document.A_TRIER));
        m.addAttribute("grafana", grafana);
        m.addAttribute("nonOuvertsTotal", n.values().stream().mapToLong(Long::longValue).sum());
        m.addAttribute("nonOuvertsParType", n);
        m.addAttribute("nonOuvertsDocuments", java.util.stream.Stream.of(Document.FACTURE, Document.OFFRE, Document.COURRIER)
                .map(n::get).filter(java.util.Objects::nonNull).mapToLong(Number::longValue).sum());
    }
}
