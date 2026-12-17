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
 * Génère des PDF de test en prenant pour modèles les 8 documents d'origine (01 à 08) : même structure,
 * mêmes articles, quantités et dates tirées au hasard. Les sociétés sont anonymes et numérotées
 * (« Entreprise 1 », « Entreprise 2 »…), un nouveau numéro pour chaque document, gardé d'une fois à l'autre.
 * Les pièges des modèles sont repris : 04 QR-facture sans montant, 05 montant du QR différent du total,
 * 06 reprise (ligne négative), offres parfois expirées, 08 courrier qui cite un montant.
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

    /** Modèle de facture ou d'offre tiré d'un des 8 documents d'origine. */
    record Modele(String code, String type, boolean allemand, String rue, String no, String npa, String lieu,
                  String prefixe, String echeance, String objet, List<Object[]> articles, List<String> conditions,
                  String piege) {}

    private static Object[] art(String designation, int qte, String pu) {
        return new Object[] {designation, qte, new BigDecimal(pu)};
    }

    static final List<Modele> MODELES = List.of(
            new Modele("01", "facture", false, "Route du Pont", "3", "1873", "Val-d'Illiez", "LV-", "30 jours net", null,
                    List.of(art("Lait entier, bidons 10 l", 42, "14.20"), art("Crème 35 %, 1 l", 36, "6.90"),
                            art("Fromage à raclette AOP, kg", 18, "24.50"), art("Beurre de cuisine, kg", 12, "13.80")), List.of(), null),
            new Modele("02", "facture", false, "Rue des Ateliers", "9", "1870", "Monthey", "BC-", "20 jours net", null,
                    List.of(art("Draps et housses, lot de 10", 64, "28.00"), art("Linge de bain, lot de 10", 52, "16.50"),
                            art("Nappes, pièce", 40, "4.80")), List.of(), null),
            new Modele("03", "facture", true, "Industriestrasse", "21", "3011", "Bern", "R-", "30 Tagen", null,
                    List.of(art("Espresso-Bohnen Hausmischung, 1 kg", 30, "32.00"), art("Entkoffeiniert, 1 kg", 6, "36.50"),
                            art("Entkalkung Kaffeemaschine", 1, "180.00")), List.of(), null),
            new Modele("04", "facture", false, "Avenue de l'Europe", "40", "1870", "Monthey", "", "à réception", null,
                    List.of(art("Remplacement tableau électrique, cuisine", 1, "1450.00"), art("Main-d'oeuvre, heures", 9, "98.00"),
                            art("Petit matériel", 1, "86.40")), List.of(), "QR sans montant"),
            new Modele("05", "facture", false, "Chemin des Scies", "2", "1872", "Troistorrents", "MB-", "30 jours net", null,
                    List.of(art("Réparation des volets, chambres 201 à 208", 8, "245.00"), art("Bois de mélèze, m²", 6, "118.00"),
                            art("Déplacement", 1, "65.00")), List.of(), "QR différent"),
            new Modele("06", "offre", false, "Route de Lausanne", "220", "1950", "Sion", "OF-", null,
                    "Remplacement du lave-vaisselle à capot",
                    List.of(art("Lave-vaisselle à capot", 1, "8900.00"), art("Adoucisseur d'eau intégré", 1, "1250.00"),
                            art("Installation et mise en service", 1, "680.00"), art("Reprise de l'ancienne machine", 1, "-400.00")),
                    List.of("Délai de livraison : 3 semaines dès la commande.", "Conditions : 30 % à la commande, solde à 30 jours.",
                            "Garantie : 24 mois pièces et main-d'oeuvre."), "reprise"),
            new Modele("07", "offre", false, "Rue du Simplon", "15", "1920", "Martigny", "AI-", null,
                    "Nouveau système de réservation",
                    List.of(art("Licence logiciel de réservation, 12 mois", 1, "2400.00"), art("Paramétrage et reprise des données", 16, "140.00"),
                            art("Formation du personnel de réception, heures", 4, "140.00"), art("Tablette de réception", 2, "549.00")),
                    List.of("Délai : mise en service en 4 semaines.", "Conditions : 50 % à la commande, 50 % à la mise en service.",
                            "Licence renouvelable chaque année au même tarif."), null),
            new Modele("08", "courrier", false, "Place du Marché", "4", "1870", "Monthey", null, null, null,
                    List.of(), List.of(), "montant cité"));

    private final Random hasard;
    private final java.util.function.IntSupplier numeros;

    /** Type réel des documents générés, pour l'afficher à côté du résultat du tri. */
    private final java.util.Map<String, String> attendus = new java.util.concurrent.ConcurrentHashMap<>();

    public java.util.Optional<String> typeAttendu(String nom) {
        return java.util.Optional.ofNullable(attendus.get(nom));
    }

    public java.util.Map<String, String> attendus() {
        return attendus;
    }

    /** Pour les tests : numéros d'entreprise à partir de 1, en mémoire. */
    public Generateur(Random hasard) {
        this.hasard = hasard;
        java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
        this.numeros = n::incrementAndGet;
    }

    /** Dans l'application : le dernier numéro d'entreprise est gardé dans le dossier des documents. */
    @org.springframework.beans.factory.annotation.Autowired
    public Generateur(@org.springframework.beans.factory.annotation.Value("${tri.dossier-documents}") String dossier) {
        this.hasard = new Random();
        java.nio.file.Path fichier = java.nio.file.Path.of(dossier).resolve(".compteur-entreprises");
        this.numeros = () -> prochainNumero(fichier);
    }

    private static synchronized int prochainNumero(java.nio.file.Path fichier) {
        try {
            int n = java.nio.file.Files.exists(fichier)
                    ? Integer.parseInt(java.nio.file.Files.readString(fichier).strip()) + 1 : 1;
            java.nio.file.Files.createDirectories(fichier.getParent());
            java.nio.file.Files.writeString(fichier, String.valueOf(n));
            return n;
        } catch (IOException | NumberFormatException e) {
            throw new IllegalStateException("compteur des entreprises illisible : " + fichier, e);
        }
    }

    /** Génère n documents, chacun d'après un des 8 modèles tiré au hasard. */
    public List<DocumentGenere> generer(int n, LocalDate aujourdhui) throws IOException {
        List<DocumentGenere> docs = new ArrayList<>();
        String lot = aujourdhui.format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + String.format("%04d", hasard.nextInt(10_000));
        for (int i = 1; i <= n; i++) {
            String nom = "doc-" + lot + "-" + String.format("%02d", i) + ".pdf";
            Modele m = MODELES.get(hasard.nextInt(MODELES.size()));
            int numero = numeros.getAsInt();
            DocumentGenere d = switch (m.type()) {
                case "facture" -> facture(nom, m, numero, aujourdhui);
                case "offre" -> offre(nom, m, numero, aujourdhui);
                default -> courrier(nom, m, numero, aujourdhui);
            };
            attendus.put(nom, d.typeAttendu());
            docs.add(d);
        }
        return docs;
    }

    private static Adresse adresse(Modele m, int numero) {
        return new Adresse("Entreprise " + numero, m.rue(), m.no(), m.npa(), m.lieu());
    }

    private static String iban(Modele m, int numero) {
        return QrFacture.iban(m.allemand() ? "00790" : "00765", String.format("%012d", 400_000_000L + numero * 7919L));
    }

    private String numeroTva() {
        return String.format("CHE-%03d.%03d.%03d", 100 + hasard.nextInt(900), hasard.nextInt(1000), hasard.nextInt(1000));
    }

    /** Lignes du modèle avec des quantités variées (les prix unitaires restent ceux du modèle). */
    private List<Object[]> lignes(Modele m) {
        List<Object[]> l = new ArrayList<>();
        for (Object[] a : m.articles()) {
            int base = (Integer) a[1];
            int qte = base == 1 ? 1 : Math.max(1, (int) Math.round(base * (0.5 + hasard.nextDouble())));
            BigDecimal pu = (BigDecimal) a[2];
            l.add(new Object[] {a[0], qte, pu, pu.multiply(BigDecimal.valueOf(qte))});
        }
        return l;
    }

    /** Arrondi aux 5 centimes, comme sur les factures d'origine. */
    private static BigDecimal cinqCentimes(BigDecimal v) {
        return v.multiply(BigDecimal.valueOf(20)).setScale(0, RoundingMode.HALF_UP).divide(BigDecimal.valueOf(20), 2, RoundingMode.UNNECESSARY);
    }

    private static String chf(BigDecimal v) {
        java.text.DecimalFormatSymbols s = new java.text.DecimalFormatSymbols();
        s.setGroupingSeparator('\'');
        s.setDecimalSeparator('.');
        return new java.text.DecimalFormat("#,##0.00", s).format(v);
    }

    private static final float[] COLS = {PagePdf.MARGE, 330, 390, 470, 539};

    private void entete(PagePdf p, Adresse a) throws IOException {
        p.gras(a.nom());
        p.ligne(a.rue() + " " + a.numero() + ", " + a.npa() + " " + a.localite());
        p.espace(16);
        p.ligne(QrFacture.HOTEL.nom());
        p.ligne("Comptabilité");
        p.ligne(QrFacture.HOTEL.rue() + " " + QrFacture.HOTEL.numero());
        p.ligne(QrFacture.HOTEL.npa() + " " + QrFacture.HOTEL.localite());
        p.espace(12);
    }

    private BigDecimal tableau(PagePdf p, List<Object[]> lignes, boolean de) throws IOException {
        p.colonnes(COLS, de ? new String[] {"Bezeichnung", "Menge", "Preis CHF", "", "Betrag CHF"}
                : new String[] {"Désignation", "Qté", "Prix unit. CHF", "", "Montant CHF"}, true);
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

    private DocumentGenere facture(String nom, Modele m, int numeroEntreprise, LocalDate aujourdhui) throws IOException {
        boolean de = m.allemand();
        Adresse a = adresse(m, numeroEntreprise);
        LocalDate date = aujourdhui.minusDays(hasard.nextInt(20));
        String numero = m.prefixe().isEmpty() ? date.getYear() + "/" + (100 + hasard.nextInt(900))
                : m.prefixe() + (m.code().equals("01") ? date.getYear() + "-" : "") + (1000 + hasard.nextInt(9000));
        List<Object[]> lignes = lignes(m);
        try (PagePdf p = new PagePdf()) {
            entete(p, a);
            p.titre(de ? "RECHNUNG" : "FACTURE");
            p.ligne((de ? "Rechnung Nr. " : "Facture n° ") + numero);
            p.ligne((de ? "Datum " : "Date ") + date.format(JJMMAAAA));
            p.ligne(de ? "Zahlbar innert " + m.echeance() : "Échéance " + m.echeance());
            p.ligne((de ? "MWST-Nr. " : "N° TVA ") + numeroTva() + (de ? " MWST" : " TVA"));
            p.espace(8);
            BigDecimal ht = tableau(p, lignes, de);
            BigDecimal tva = ht.multiply(TVA).setScale(2, RoundingMode.HALF_UP);
            BigDecimal ttc = cinqCentimes(ht.add(tva));
            p.colonnes(COLS, new String[] {de ? "Total exkl. MWST" : "Total hors TVA", "", "", "", chf(ht)}, false);
            p.colonnes(COLS, new String[] {de ? "MWST 8.1 %" : "TVA 8.1 %", "", "", "", chf(tva)}, false);
            p.colonnes(COLS, new String[] {de ? "TOTAL ZU BEZAHLEN" : "TOTAL À PAYER", "", "", "", chf(ttc)}, true);
            p.espace(8);
            BigDecimal montantQr = ttc;
            String description = "facture";
            if ("QR sans montant".equals(m.piege())) {
                montantQr = null;
                description = "facture, QR sans montant";
                p.ligne("Le montant n'est pas imprimé dans la section paiement : merci de reporter le total.");
            } else if ("QR différent".equals(m.piege())) {
                montantQr = montantDifferent(ttc);
                description = "facture, montant du QR différent du total";
            }
            String reference = QrFacture.referenceRf(numero.replaceAll("[^0-9]", ""));
            bulletin(p, a, iban(m, numeroEntreprise), montantQr, reference, numero, de);
            return new DocumentGenere(nom, "facture", description + " (modèle " + m.code() + (de ? ", allemand" : "") + ")",
                    p.octets(), a.nom(), adresseCourriel(a.nom(), de ? "buchhaltung" : "comptabilite"),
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

    private void bulletin(PagePdf p, Adresse a, String iban, BigDecimal montant, String reference, String numero,
                          boolean de) throws IOException {
        float haut = 297;                      // section paiement : 105 mm en bas de page
        p.texteA(PagePdf.MARGE, haut - 20, de ? "Zahlteil" : "Section paiement", true, 11);
        String contenu = QrFacture.contenu(iban, a, montant, reference, (de ? "Rechnung " : "Facture ") + numero);
        p.qr(QrFacture.code(contenu), PagePdf.MARGE, haut - 30 - 130, 130);
        float x = 220;
        float y = haut - 40;
        p.texteA(x, y, de ? "Konto / Zahlbar an" : "Compte / Payable à", true, 8);
        p.texteA(x, y - 12, iban.replaceAll("(.{4})", "$1 ").trim(), false, 9);
        p.texteA(x, y - 24, a.nom(), false, 9);
        p.texteA(x, y - 36, a.rue() + " " + a.numero(), false, 9);
        p.texteA(x, y - 48, a.npa() + " " + a.localite(), false, 9);
        p.texteA(x, y - 66, de ? "Referenz" : "Référence", true, 8);
        p.texteA(x, y - 78, reference, false, 9);
        p.texteA(x, y - 96, de ? "Währung  Betrag" : "Monnaie  Montant", true, 8);
        p.texteA(x, y - 108, montant == null ? "CHF" : "CHF " + chf(montant).replace("'", " "), false, 9);
    }

    private DocumentGenere offre(String nom, Modele m, int numeroEntreprise, LocalDate aujourdhui) throws IOException {
        Adresse a = adresse(m, numeroEntreprise);
        LocalDate date = aujourdhui.minusDays(hasard.nextInt(30));
        boolean expiree = hasard.nextDouble() < 0.15;
        LocalDate validite = expiree ? aujourdhui.minusDays(1 + hasard.nextInt(10)) : aujourdhui.plusDays(20 + hasard.nextInt(40));
        String numero = m.prefixe() + date.getYear() % 100 + "-" + String.format("%04d", hasard.nextInt(10_000));
        List<Object[]> lignes = lignes(m);
        try (PagePdf p = new PagePdf()) {
            entete(p, a);
            p.titre("OFFRE");
            p.ligne("Offre n° " + numero);
            p.ligne("Date " + date.format(JJMMAAAA));
            p.ligne("Valable jusqu'au " + validite.format(JJMMAAAA));
            p.ligne("Objet " + m.objet());
            p.espace(6);
            p.ligne("Madame, Monsieur, suite à votre demande, nous avons le plaisir de vous soumettre notre offre.");
            p.espace(6);
            BigDecimal ht = tableau(p, lignes, false);
            BigDecimal tva = ht.multiply(TVA).setScale(2, RoundingMode.HALF_UP);
            p.colonnes(COLS, new String[] {"Total hors TVA", "", "", "", chf(ht)}, false);
            p.colonnes(COLS, new String[] {"TVA 8.1 %", "", "", "", chf(tva)}, false);
            p.colonnes(COLS, new String[] {"TOTAL", "", "", "", chf(cinqCentimes(ht.add(tva)))}, true);
            p.espace(8);
            for (String c : m.conditions()) {
                p.ligne(c);
            }
            p.espace(6);
            p.ligne("Dans l'attente de votre commande, nous vous adressons nos meilleures salutations.");
            String description = "offre" + (expiree ? ", expirée" : "") + ("reprise".equals(m.piege()) ? ", avec reprise" : "")
                    + " (modèle " + m.code() + ")";
            return new DocumentGenere(nom, "offre", description, p.octets(),
                    a.nom(), adresseCourriel(a.nom(), "ventes"), "Votre offre " + numero);
        }
    }

    private DocumentGenere courrier(String nom, Modele m, int numeroEntreprise, LocalDate aujourdhui) throws IOException {
        Adresse a = adresse(m, numeroEntreprise);
        LocalDate date = aujourdhui.minusDays(hasard.nextInt(10));
        LocalDate fete = date.plusDays(10 + hasard.nextInt(20));
        LocalDate inscription = fete.minusDays(5);
        DateTimeFormatter longue = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.FRENCH);
        try (PagePdf p = new PagePdf()) {
            entete(p, a);
            p.titre("Invitation");
            p.ligne("Date " + date.format(JJMMAAAA));
            p.espace(8);
            p.ligne("Chères et chers membres,");
            p.ligne("Nous avons le plaisir de vous convier à notre apéritif de fin d'année,");
            p.ligne("le " + fete.format(longue) + " à 18 h 30, à la salle communale de " + m.lieu() + ".");
            p.ligne("La participation est offerte. La cotisation " + (fete.getYear() + 1) + " (CHF 350.-) vous sera facturée en janvier.");
            p.ligne("Merci de vous inscrire avant le " + inscription.format(DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.FRENCH)) + ".");
            p.espace(8);
            p.ligne("Avec nos meilleures salutations,");
            p.ligne("Le comité");
            return new DocumentGenere(nom, "courrier", "courrier citant un montant (modèle 08)", p.octets(),
                    a.nom(), adresseCourriel(a.nom(), "info"), "Invitation : apéritif de fin d'année");
        }
    }
}
