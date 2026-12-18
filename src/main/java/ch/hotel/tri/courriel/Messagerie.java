package ch.hotel.tri.courriel;

import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.search.FlagTerm;
import jakarta.mail.util.ByteArrayDataSource;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * La boîte mail générique de l'hôtel : envoi (SMTP) et relève (IMAP) des e-mails.
 * Un e-mail relevé est marqué « lu » sur le serveur ; il n'est jamais effacé.
 */
@Service
public class Messagerie {

    /** Une pièce jointe PDF. */
    public record PieceJointe(String nom, byte[] contenu) {}

    /** Un e-mail non lu, avec ses pièces jointes PDF. */
    public record Courriel(String messageId, String expediteur, String sujet, Date envoyeLe, List<PieceJointe> pdfs) {}

    private final String adresse;
    private final String hote;
    private final int smtpPort;
    private final int imapPort;
    private final String utilisateur;
    private final String motDePasse;

    public Messagerie(@Value("${tri.courriel.adresse}") String adresse,
                      @Value("${tri.courriel.hote}") String hote,
                      @Value("${tri.courriel.smtp-port}") int smtpPort,
                      @Value("${tri.courriel.imap-port}") int imapPort,
                      @Value("${tri.courriel.utilisateur}") String utilisateur,
                      @Value("${tri.courriel.mot-de-passe}") String motDePasse) {
        this.adresse = adresse;
        this.hote = hote;
        this.smtpPort = smtpPort;
        this.imapPort = imapPort;
        this.utilisateur = utilisateur;
        this.motDePasse = motDePasse;
    }

    public String adresse() {
        return adresse;
    }

    private Session session() {
        Properties p = new Properties();
        p.put("mail.smtp.host", hote);
        p.put("mail.smtp.port", String.valueOf(smtpPort));
        p.put("mail.smtp.connectiontimeout", "5000");
        p.put("mail.smtp.timeout", "10000");
        p.put("mail.imap.host", hote);
        p.put("mail.imap.port", String.valueOf(imapPort));
        p.put("mail.imap.connectiontimeout", "5000");
        p.put("mail.imap.timeout", "20000");
        p.put("mail.mime.charset", "UTF-8");
        return Session.getInstance(p);
    }

    /** Envoie un e-mail texte depuis la boîte de l'hôtel (réponse à un fournisseur). */
    public void envoyerDepuisHotel(String destinataire, String sujet, String texte) throws MessagingException {
        MimeMessage m = new MimeMessage(session());
        try {
            m.setFrom(new InternetAddress(adresse, "BF IA Les Creas", "UTF-8"));
        } catch (UnsupportedEncodingException e) {
            throw new MessagingException(e.getMessage(), e);
        }
        InternetAddress a = new InternetAddress(destinataire, true);
        m.setRecipient(Message.RecipientType.TO, a);
        m.setSubject(sujet, "UTF-8");
        m.setSentDate(new Date());
        m.setText(texte, "UTF-8");
        Transport.send(m);
    }

    /** Envoie un e-mail à la boîte de l'hôtel, avec un PDF en pièce jointe. */
    public void envoyer(String deNom, String deAdresse, String sujet, String texte, String nomPdf, byte[] pdf)
            throws MessagingException {
        Session s = session();
        MimeMessage m = new MimeMessage(s);
        try {
            m.setFrom(new InternetAddress(deAdresse, deNom, "UTF-8"));
        } catch (UnsupportedEncodingException e) {
            throw new MessagingException(e.getMessage(), e);
        }
        m.setRecipient(Message.RecipientType.TO, new InternetAddress(adresse));
        m.setSubject(sujet, "UTF-8");
        m.setSentDate(new Date());
        MimeBodyPart corps = new MimeBodyPart();
        corps.setText(texte, "UTF-8");
        MimeBodyPart pj = new MimeBodyPart();
        pj.setDataHandler(new jakarta.activation.DataHandler(new ByteArrayDataSource(pdf, "application/pdf")));
        pj.setFileName(nomPdf);
        MimeMultipart mp = new MimeMultipart();
        mp.addBodyPart(corps);
        mp.addBodyPart(pj);
        m.setContent(mp);
        // Au démarrage, le serveur mail peut mettre quelques secondes à répondre : on réessaie.
        for (int essai = 1; ; essai++) {
            try {
                Transport.send(m);
                return;
            } catch (MessagingException e) {
                if (essai >= 5) {
                    throw e;
                }
                try {
                    Thread.sleep(1000L * essai);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /**
     * Relève les e-mails non lus de la boîte. Chaque e-mail est remis au traitement, puis marqué
     * lu ; si le traitement échoue, il reste non lu et sera relevé la fois suivante.
     */
    public int relever(Traitement traitement) throws MessagingException, IOException {
        try (Store store = session().getStore("imap")) {
            store.connect(hote, imapPort, utilisateur, motDePasse);
            Folder inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_WRITE);
            try {
                Message[] nonLus = inbox.search(new FlagTerm(new Flags(Flags.Flag.SEEN), false));
                for (Message m : nonLus) {
                    List<PieceJointe> pdfs = new ArrayList<>();
                    collecterPdf(m, pdfs);
                    String de = m.getFrom() != null && m.getFrom().length > 0 ? m.getFrom()[0].toString() : "";
                    String id = m instanceof MimeMessage mm ? mm.getMessageID() : null;
                    traitement.traiter(new Courriel(id, MimeUtility.decodeText(de), m.getSubject(), m.getSentDate(), pdfs));
                    m.setFlag(Flags.Flag.SEEN, true);
                }
                return nonLus.length;
            } finally {
                inbox.close(false);
            }
        }
    }

    @FunctionalInterface
    public interface Traitement {
        void traiter(Courriel c) throws IOException;
    }

    private static void collecterPdf(Part p, List<PieceJointe> pdfs) throws MessagingException, IOException {
        if (p.isMimeType("multipart/*")) {
            Multipart mp = (Multipart) p.getContent();
            for (int i = 0; i < mp.getCount(); i++) {
                collecterPdf(mp.getBodyPart(i), pdfs);
            }
            return;
        }
        String nom = p.getFileName() == null ? null : MimeUtility.decodeText(p.getFileName());
        boolean pdf = p.isMimeType("application/pdf") || (nom != null && nom.toLowerCase().endsWith(".pdf"));
        if (pdf) {
            pdfs.add(new PieceJointe(nom == null ? "piece-jointe.pdf" : nom, p.getInputStream().readAllBytes()));
        }
    }
}
