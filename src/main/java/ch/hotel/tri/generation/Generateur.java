package ch.hotel.tri.generation;

import ch.hotel.tri.generation.QrFacture.Adresse;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.springframework.stereotype.Service;

/**
 * Génère au hasard des PDF semblables à ceux que l'hôtel reçoit : factures avec QR-facture,
 * offres et courrier, en français ou en allemand, avec quelques pièges (QR sans montant,
 * montant du QR différent du total, offre expirée, courrier qui cite un montant).
 */
@Service
public class Generateur {

    /** Un document généré : le PDF et ce qu'il est vraiment (pour comparer avec le tri). */
    public record DocumentGenere(String nom, String typeAttendu, String description, byte[] pdf,
                                 String expediteurNom, String expediteurAdresse, String sujet) {}

    /** Adresse e-mail fictive d'un expéditeur, tirée de son nom. */
    static String adresseCourriel(String nom, String boite) {
        String n = java.text.Normalizer.normalize(nom.toLowerCase(), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("\\b(sa|sarl|ag|gmbh|fils)\\b", "")
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        return boite + "@" + n + ".local";
    }

    private static final BigDecimal TVA = new BigDecimal("0.081");
    private static final DateTimeFormatter JJMMAAAA = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    record Fournisseur(Adresse adresse, String iban, boolean allemand, List<String[]> articles) {}

    private static final List<Fournisseur> FOURNISSEURS = List.of(
            f("Laiterie du Val-d'Illiez SA", "Rue du Village", "4", "1873", "Val-d'Illiez", "00765", false,
                    "Lait entier 1 l", "1.65", "Beurre de cuisine 1 kg", "14.20", "Raclette du Valais AOP kg", "24.80", "Yogourt nature 180 g", "0.95"),
            f("Blanchisserie du Chablais Sàrl", "Avenue de la Gare", "21", "1870", "Monthey", "00767", false,
                    "Draps 160x200 (lavage)", "3.80", "Serviettes de bain", "1.40", "Peignoirs", "4.50", "Nappes restaurant", "5.20"),
            f("Kaffeerösterei Berner AG", "Bahnhofstrasse", "8", "3011", "Bern", "00790", true,
                    "Kaffeebohnen Hausmischung 1 kg", "28.50", "Espresso Bio 1 kg", "32.00", "Entkalker 1 l", "12.90"),
            f("Électricité Gex-Collet Sàrl", "Chemin des Artisans", "3", "1872", "Troistorrents", "00768", false,
                    "Heure de travail électricien", "98.00", "Déplacement", "45.00", "Luminaire LED couloir", "129.00", "Disjoncteur 16 A", "38.50"),
            f("Menuiserie Berthoud & Fils SA", "Route de Morgins", "45", "1875", "Morgins", "00765", false,
                    "Heure de travail menuisier", "92.00", "Porte de chambre chêne", "890.00", "Plinthes mélèze (m)", "18.50"),
            f("Alpinfo Sàrl", "Rue du Simplon", "17", "1920", "Martigny", "00765", false,
                    "Licence logiciel de réservation, 12 mois", "2400.00", "Heure de support", "140.00", "Tablette réception", "649.00"),
            f("Equipements Pro-Cuisine SA", "Rue de l'Industrie", "30", "1950", "Sion", "00767", false,
                    "Four mixte 10 niveaux", "9800.00", "Installation et mise en service", "650.00", "Formation du personnel (h)", "120.00"),
            f("Getränke Imhof GmbH", "Industriestrasse", "12", "3900", "Brig", "00790", true,
                    "Mineralwasser 50 cl (Kiste 24)", "21.60", "Apfelsaft 1 l", "2.90", "Bier Lager 33 cl (Kiste 24)", "38.40"),
            f("Fleuriste Les Dents-du-Midi", "Place Centrale", "2", "1874", "Champéry", "00768", false,
                    "Bouquet réception", "85.00", "Composition de table", "35.00", "Plantes vertes (location mois)", "60.00"));

    private static Fournisseur f(String nom, String rue, String no, String npa, String lieu, String clearing,
                                 boolean allemand, String... articles) {
        List<String[]> a = new ArrayList<>();
        for (int i = 0; i < articles.length; i += 2) {
            a.add(new String[] {articles[i], articles[i + 1]});
        }
        String compte = String.format("%012d", Math.abs(nom.hashCode()) % 1_000_000_000_000L);
        return new Fournisseur(new Adresse(nom, rue, no, npa, lieu), QrFacture.iban(clearing, compte), allemand, a);
    }

    private final Random hasard;

    /** Type réel des documents générés, pour l'afficher à côté du résultat du tri. */
    private final java.util.Map<String, String> attendus = new java.util.concurrent.ConcurrentHashMap<>();

    public java.util.Optional<String> typeAttendu(String nom) {
        return java.util.Optional.ofNullable(attendus.get(nom));
    }

    public java.util.Map<String, String> attendus() {
        return attendus;
    }

    public Generateur() {
        this(new Random());
    }

    public Generateur(Random hasard) {
        this.hasard = hasard;
    }

    /** Génère n documents : environ 50 % de factures, 30 % d'offres et 20 % de courrier. */
    public List<DocumentGenere> generer(int n, LocalDate aujourdhui) throws IOException {
        List<DocumentGenere> docs = new ArrayList<>();
        String lot = aujourdhui.format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + String.format("%04d", hasard.nextInt(10_000));
        for (int i = 1; i <= n; i++) {
            String nom = "doc-" + lot + "-" + String.format("%02d", i) + ".pdf";
            double t = hasard.nextDouble();
            DocumentGenere d = t < 0.5 ? facture(nom, aujourdhui) : t < 0.8 ? offre(nom, aujourdhui) : courrier(nom, aujourdhui);
            attendus.put(nom, d.typeAttendu());
            docs.add(d);
        }
        return docs;
    }

    private Fournisseur fournisseur(boolean pourOffre) {
        while (true) {
            Fournisseur f = FOURNISSEURS.get(hasard.nextInt(FOURNISSEURS.size()));
            if (!pourOffre || !f.allemand() || hasard.nextBoolean()) {
                return f;
            }
        }
    }

    private List<Object[]> lignes(Fournisseur f) {
        List<Object[]> lignes = new ArrayList<>();
        int nb = 1 + hasard.nextInt(Math.min(4, f.articles().size()));
        List<String[]> articles = new ArrayList<>(f.articles());
        java.util.Collections.shuffle(articles, hasard);
        for (int i = 0; i < nb; i++) {
            BigDecimal pu = new BigDecimal(articles.get(i)[1]);
            int qte = pu.compareTo(new BigDecimal("500")) > 0 ? 1 + hasard.nextInt(2) : 1 + hasard.nextInt(40);
            lignes.add(new Object[] {articles.get(i)[0], qte, pu, pu.multiply(BigDecimal.valueOf(qte))});
        }
        return lignes;
    }

    private static String chf(BigDecimal v) {
        java.text.DecimalFormatSymbols s = new java.text.DecimalFormatSymbols();
        s.setGroupingSeparator('\'');
        s.setDecimalSeparator('.');
        return new java.text.DecimalFormat("#,##0.00", s).format(v);
    }

    private static final float[] COLS = {PagePdf.MARGE, 330, 390, 470, 539};

    private void entete(PagePdf p, Adresse a, LocalDate date, boolean allemand) throws IOException {
        p.gras(a.nom());
        p.ligne(a.rue() + " " + a.numero());
        p.ligne(a.npa() + " " + a.localite());
        p.espace(14);
        p.ligne(QrFacture.HOTEL.nom());
        p.ligne(QrFacture.HOTEL.rue() + " " + QrFacture.HOTEL.numero());
        p.ligne(QrFacture.HOTEL.npa() + " " + QrFacture.HOTEL.localite());
        p.espace(10);
        p.ligne((allemand ? "Datum: " : "Date : ") + date.format(JJMMAAAA));
        p.espace(10);
    }

    private BigDecimal tableau(PagePdf p, List<Object[]> lignes, boolean allemand) throws IOException {
        p.colonnes(COLS, allemand ? new String[] {"Bezeichnung", "Menge", "Preis", "", "Betrag CHF"}
                : new String[] {"Désignation", "Quantité", "Prix unit.", "", "Montant CHF"}, true);
        p.trait();
        BigDecimal ht = BigDecimal.ZERO;
        for (Object[] l : lignes) {
            BigDecimal montant = (BigDecimal) l[3];
            p.colonnes(COLS, new String[] {(String) l[0], String.valueOf(l[1]), chf((BigDecimal) l[2]), "", chf(montant)}, false);
            ht = ht.add(montant);
        }
        p.trait();
        return ht;
    }

    private DocumentGenere facture(String nom, LocalDate aujourdhui) throws IOException {
        Fournisseur f = fournisseur(false);
        boolean de = f.allemand();
        LocalDate date = aujourdhui.minusDays(hasard.nextInt(30));
        String numero = (de ? "R-" : "F-") + date.getYear() + "-" + (1000 + hasard.nextInt(9000));
        List<Object[]> lignes = lignes(f);
        try (PagePdf p = new PagePdf()) {
            entete(p, f.adresse(), date, de);
            p.titre((de ? "Rechnung Nr. " : "Facture n° ") + numero);
            BigDecimal ht = tableau(p, lignes, de);
            BigDecimal tva = ht.multiply(TVA).setScale(2, RoundingMode.HALF_UP);
            BigDecimal ttc = ht.add(tva);
            p.colonnes(COLS, new String[] {de ? "Total exkl. MWST" : "Total HT", "", "", "", chf(ht)}, false);
            p.colonnes(COLS, new String[] {de ? "MWST 8.1 %" : "TVA 8.1 %", "", "", "", chf(tva)}, false);
            p.colonnes(COLS, new String[] {de ? "Total inkl. MWST" : "Total TTC à payer", "", "", "", chf(ttc)}, true);
            p.espace(10);
            p.ligne(de ? "Zahlbar innert 30 Tagen mit beiliegendem QR-Einzahlungsschein."
                       : "Payable à 30 jours au moyen du bulletin de paiement QR ci-dessous.");

            // Pièges : QR sans montant (10 %), montant du QR différent du total (10 %)
            double piege = hasard.nextDouble();
            BigDecimal montantQr = piege < 0.1 ? null
                    : piege < 0.2 ? montantDifferent(ttc) : ttc;
            String description = piege < 0.1 ? "facture, QR sans montant"
                    : piege < 0.2 ? "facture, montant du QR différent du total" : "facture";
            String reference = QrFacture.referenceRf(numero.replaceAll("[^0-9]", ""));
            bulletin(p, f, montantQr, reference, numero, de);
            return new DocumentGenere(nom, "facture", description + (de ? " (allemand)" : ""), p.octets(),
                    f.adresse().nom(), adresseCourriel(f.adresse().nom(), de ? "buchhaltung" : "comptabilite"),
                    (de ? "Rechnung " : "Facture ") + numero);
        }
    }

    /** Un montant proche du total mais différent (0.5 à 3 %, au moins 1 franc), toujours positif. */
    private BigDecimal montantDifferent(BigDecimal ttc) {
        BigDecimal ecart = ttc.multiply(BigDecimal.valueOf(0.005 + hasard.nextDouble() * 0.025))
                .setScale(2, RoundingMode.HALF_UP).max(BigDecimal.ONE);
        BigDecimal moins = ttc.subtract(ecart);
        return moins.signum() > 0 && hasard.nextBoolean() ? moins : ttc.add(ecart);
    }

    private void bulletin(PagePdf p, Fournisseur f, BigDecimal montant, String reference, String numero,
                          boolean de) throws IOException {
        float haut = 297;                      // section paiement : 105 mm en bas de page
        p.texteA(PagePdf.MARGE, haut - 20, de ? "Zahlteil" : "Section paiement", true, 11);
        String contenu = QrFacture.contenu(f.iban(), f.adresse(), montant, reference,
                (de ? "Rechnung " : "Facture ") + numero);
        p.qr(QrFacture.code(contenu), PagePdf.MARGE, haut - 30 - 130, 130);
        float x = 220;
        float y = haut - 40;
        p.texteA(x, y, de ? "Konto / Zahlbar an" : "Compte / Payable à", true, 8);
        p.texteA(x, y - 12, f.iban().replaceAll("(.{4})", "$1 ").trim(), false, 9);
        p.texteA(x, y - 24, f.adresse().nom(), false, 9);
        p.texteA(x, y - 36, f.adresse().npa() + " " + f.adresse().localite(), false, 9);
        p.texteA(x, y - 54, de ? "Referenz" : "Référence", true, 8);
        p.texteA(x, y - 66, reference, false, 9);
        p.texteA(x, y - 84, de ? "Betrag" : "Montant", true, 8);
        p.texteA(x, y - 96, montant == null ? "CHF ________" : "CHF " + chf(montant), false, 9);
    }

    private DocumentGenere offre(String nom, LocalDate aujourdhui) throws IOException {
        Fournisseur f = fournisseur(true);
        boolean de = f.allemand();
        LocalDate date = aujourdhui.minusDays(hasard.nextInt(40));
        boolean expiree = hasard.nextDouble() < 0.15;
        LocalDate validite = expiree ? aujourdhui.minusDays(1 + hasard.nextInt(10)) : date.plusDays(30 + hasard.nextInt(31));
        List<Object[]> lignes = lignes(f);
        boolean reprise = hasard.nextDouble() < 0.25;
        if (reprise) {
            BigDecimal r = new BigDecimal(-(50 + hasard.nextInt(400)));
            lignes.add(new Object[] {de ? "Rücknahme Altgerät" : "Reprise de l'ancien matériel", 1, r, r});
        }
        try (PagePdf p = new PagePdf()) {
            entete(p, f.adresse(), date, de);
            String numero = (de ? "A-" : "O-") + date.getYear() + "-" + (100 + hasard.nextInt(900));
            p.titre((de ? "Angebot Nr. " : "Offre n° ") + numero);
            BigDecimal ht = tableau(p, lignes, de);
            p.colonnes(COLS, new String[] {de ? "Total exkl. MWST" : "Total HT", "", "", "", chf(ht)}, true);
            p.ligne(de ? "MWST 8.1 % wird zusätzlich verrechnet." : "TVA 8.1 % en sus.");
            p.espace(10);
            p.ligne((de ? "Dieses Angebot ist gültig bis " : "Cette offre est valable jusqu'au ") + validite.format(JJMMAAAA) + ".");
            p.ligne(de ? "Wir freuen uns auf Ihren Auftrag." : "Dans l'attente de votre commande, nous vous adressons nos meilleures salutations.");
            String description = "offre" + (expiree ? ", expirée" : "") + (reprise ? ", avec reprise" : "") + (de ? " (allemand)" : "");
            return new DocumentGenere(nom, "offre", description, p.octets(),
                    f.adresse().nom(), adresseCourriel(f.adresse().nom(), de ? "verkauf" : "ventes"),
                    (de ? "Ihr Angebot " : "Votre offre ") + numero);
        }
    }

    private static final String[][] COURRIERS = {
            {"Société de développement de Champéry", "Invitation à l'assemblée générale",
                    "Nous avons le plaisir de vous inviter à notre assemblée générale annuelle, suivie d'un apéritif.",
                    "La cotisation annuelle de CHF 350.00 vous sera facturée séparément en janvier.", "courrier citant un montant"},
            {"Office du tourisme Région Dents du Midi", "Calendrier des manifestations",
                    "Veuillez trouver ci-joint le calendrier des manifestations de la saison d'hiver.",
                    "Merci de le mettre à disposition de vos hôtes à la réception.", "courrier"},
            {"Service cantonal de l'environnement", "Information : tri des déchets",
                    "Dès le 1er février, les déchets de cuisine doivent être collectés séparément.",
                    "Une séance d'information aura lieu à la salle communale.", "courrier"},
            {"Association hôtelière du Valais", "Rappel : formation continue",
                    "Le prochain cours « Accueil et réclamations » aura lieu le mois prochain à Sion.",
                    "L'inscription est gratuite pour les membres. Places limitées.", "courrier"},
            {"Alpinfo Sàrl", "Remerciements",
                    "Nous vous remercions pour votre confiance et votre paiement de CHF 2'592.00 bien reçu.",
                    "Aucune action n'est requise de votre part.", "courrier citant un montant"},
    };

    private DocumentGenere courrier(String nom, LocalDate aujourdhui) throws IOException {
        String[] c = COURRIERS[hasard.nextInt(COURRIERS.length)];
        LocalDate date = aujourdhui.minusDays(hasard.nextInt(20));
        try (PagePdf p = new PagePdf()) {
            entete(p, new Adresse(c[0], "Case postale", String.valueOf(10 + hasard.nextInt(90)), "1870", "Monthey"), date, false);
            p.titre(c[1]);
            p.ligne("Madame, Monsieur,");
            p.espace(6);
            p.ligne(c[2]);
            p.ligne(c[3]);
            p.espace(6);
            p.ligne("Nous vous prions d'agréer nos salutations distinguées.");
            p.espace(10);
            p.ligne(c[0]);
            return new DocumentGenere(nom, "courrier", c[4], p.octets(),
                    c[0], adresseCourriel(c[0], "info"), c[1]);
        }
    }
}
