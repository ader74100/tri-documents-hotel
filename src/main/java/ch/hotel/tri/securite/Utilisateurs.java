package ch.hotel.tri.securite;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** Comptes du site (table utilisateurs) : mots de passe hachés avec BCrypt, jamais stockés en clair. */
@Service
public class Utilisateurs implements UserDetailsService {

    public static final int LONGUEUR_MINIMALE = 10;

    private final JdbcClient jdbc;
    private final PasswordEncoder encodeur;
    private volatile boolean existe;

    public Utilisateurs(JdbcClient jdbc, PasswordEncoder encodeur) {
        this.jdbc = jdbc;
        this.encodeur = encodeur;
    }

    /** Vrai dès qu'un compte existe (l'installation est alors fermée). */
    public boolean auMoinsUn() {
        if (!existe) {
            existe = jdbc.sql("SELECT COUNT(*) FROM utilisateurs").query(Long.class).single() > 0;
        }
        return existe;
    }

    /** Relit la table au prochain appel (utile si des comptes ont été supprimés directement en base). */
    public void rafraichir() {
        existe = false;
    }

    /** Crée le premier compte. Refusé si un compte existe déjà. Renvoie un message d'erreur, ou vide si c'est fait. */
    public synchronized Optional<String> creerPremier(String identifiant, String motDePasse, String confirmation) {
        if (auMoinsUn()) {
            return Optional.of("Un compte existe déjà : connectez-vous.");
        }
        Optional<String> erreur = verifier(identifiant, motDePasse, confirmation);
        if (erreur.isPresent()) {
            return erreur;
        }
        jdbc.sql("INSERT INTO utilisateurs (identifiant, mot_de_passe, cree_le) VALUES (:i, :m, :t)")
                .param("i", identifiant.strip()).param("m", encodeur.encode(motDePasse)).param("t", LocalDateTime.now())
                .update();
        existe = true;
        return Optional.empty();
    }

    /** Change le mot de passe d'un compte, après vérification de l'ancien. */
    public Optional<String> changer(String identifiant, String ancien, String nouveau, String confirmation) {
        var hache = jdbc.sql("SELECT mot_de_passe FROM utilisateurs WHERE identifiant = :i").param("i", identifiant)
                .query(String.class).optional();
        if (hache.isEmpty() || !encodeur.matches(ancien == null ? "" : ancien, hache.get())) {
            return Optional.of("Mot de passe actuel incorrect.");
        }
        Optional<String> erreur = verifier(identifiant, nouveau, confirmation);
        if (erreur.isPresent()) {
            return erreur;
        }
        jdbc.sql("UPDATE utilisateurs SET mot_de_passe = :m WHERE identifiant = :i")
                .param("m", encodeur.encode(nouveau)).param("i", identifiant).update();
        return Optional.empty();
    }

    static Optional<String> verifier(String identifiant, String motDePasse, String confirmation) {
        if (identifiant == null || !identifiant.strip().matches("[A-Za-z0-9._@-]{3,100}")) {
            return Optional.of("Identifiant : 3 à 100 caractères (lettres, chiffres, . _ @ -).");
        }
        if (motDePasse == null || motDePasse.length() < LONGUEUR_MINIMALE) {
            return Optional.of("Le mot de passe doit contenir au moins " + LONGUEUR_MINIMALE + " caractères.");
        }
        if (motDePasse.length() > 72) {
            return Optional.of("Le mot de passe ne doit pas dépasser 72 caractères.");
        }
        if (!motDePasse.equals(confirmation)) {
            return Optional.of("Les deux mots de passe ne sont pas identiques.");
        }
        return Optional.empty();
    }

    @Override
    public UserDetails loadUserByUsername(String identifiant) {
        return jdbc.sql("SELECT identifiant, mot_de_passe FROM utilisateurs WHERE identifiant = :i")
                .param("i", identifiant)
                .query((rs, n) -> User.withUsername(rs.getString(1)).password(rs.getString(2)).roles("HOTEL").build())
                .optional().orElseThrow(() -> new UsernameNotFoundException("compte inconnu"));
    }
}
