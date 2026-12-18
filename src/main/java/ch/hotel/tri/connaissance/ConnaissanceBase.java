package ch.hotel.tri.connaissance;

import java.util.List;
import org.springframework.stereotype.Service;

/** Règles de la maison + mémoire des fournisseurs, lues dans la base à chaque appel. */
@Service
public class ConnaissanceBase implements Connaissance {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ConnaissanceBase.class);

    private final Regles regles;
    private final MemoireFournisseurs memoire;

    public ConnaissanceBase(Regles regles, MemoireFournisseurs memoire) {
        this.regles = regles;
        this.memoire = memoire;
    }

    @Override
    public Complement pour(String portee, String iban, String textePdf) {
        List<String> r = regles.actives(portee);
        StringBuilder s = new StringBuilder();
        if (!r.isEmpty()) {
            s.append("\n\nRègles de la maison, à respecter en plus des consignes ci-dessus :\n");
            r.forEach(t -> s.append("- ").append(t).append('\n'));
        }
        List<MemoireFournisseurs.Exemple> ex;
        try {
            ex = Connaissance.TRI.equals(portee) ? List.of() : memoire.exemples(portee, iban, textePdf);
        } catch (RuntimeException e) {
            LOG.warn("Mémoire des fournisseurs illisible : {}", e.getMessage());
            ex = List.of();   // les règles restent envoyées
        }
        s.append(MemoireFournisseurs.consigne(portee, ex));
        return new Complement(s.toString(), r.size(), ex.size(), ex.isEmpty() ? null : ex.get(0).fournisseur());
    }
}
