package ch.bfia.prospection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class ProspectsTest {

    @Autowired Prospects prospects;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void vider() {
        jdbc.sql("DELETE FROM prospects").update();
        jdbc.sql("DELETE FROM ne_plus_contacter").update();
    }

    private static Prospects.Saisie hotel(String nom, String site, String courriel) {
        return new Prospects.Saisie(nom, "Champéry", "vs", "FR", site, courriel, 30, true, null);
    }

    @Test
    void ajoutNettoieEtCalculeLeDomaine() {
        long id = prospects.ajouter(hotel("Hôtel des Cimes", "www.hotel-cimes.ch", "Info@Hotel-Cimes.ch"));
        var p = prospects.parId(id).orElseThrow();
        assertThat(p.site()).isEqualTo("https://www.hotel-cimes.ch");
        assertThat(p.domaine()).isEqualTo("hotel-cimes.ch");
        assertThat(p.courriel()).isEqualTo("info@hotel-cimes.ch");
        assertThat(p.canton()).isEqualTo("VS");
        assertThat(p.langue()).isEqualTo("fr");
        assertThat(p.statut()).isEqualTo(Prospects.A_ETUDIER);
        assertThat(p.source()).isEqualTo(Prospects.MANUEL);
    }

    @Test
    void refuseLesDoublonsEtLesSaisiesInvalides() {
        prospects.ajouter(hotel("Hôtel des Cimes", "hotel-cimes.ch", null));
        assertThatThrownBy(() -> prospects.ajouter(hotel("Autre nom", "https://www.hotel-cimes.ch/fr", null)))
                .hasMessageContaining("déjà dans la liste");
        assertThatThrownBy(() -> prospects.ajouter(hotel("HÔTEL DES CIMES", null, null)))
                .hasMessageContaining("déjà dans la liste");
        assertThatThrownBy(() -> prospects.ajouter(hotel(" ", null, null))).hasMessageContaining("obligatoire");
        assertThatThrownBy(() -> prospects.ajouter(new Prospects.Saisie("X", null, "ZZ", null, null, null, null, null, null)))
                .hasMessageContaining("canton inconnu");
        assertThatThrownBy(() -> prospects.ajouter(hotel("Y", null, "pas-une-adresse"))).hasMessageContaining("invalide");
    }

    @Test
    void stopEffaceLaFicheEtBloquePourToujours() {
        long id = prospects.ajouter(hotel("Hôtel des Cimes", "hotel-cimes.ch", "info@hotel-cimes.ch"));
        assertThat(prospects.nePlusContacter(id, Prospects.STOP)).isTrue();
        assertThat(prospects.parId(id)).isEmpty();
        assertThat(prospects.nePlusContacter()).hasSize(1);
        // ni par le site, ni par l'adresse, ni par une autre adresse du même domaine
        assertThatThrownBy(() -> prospects.ajouter(hotel("Hôtel des Cimes", "www.hotel-cimes.ch", null)))
                .hasMessageContaining("ne plus être contacté");
        assertThatThrownBy(() -> prospects.ajouter(hotel("Nouveau nom", null, "direction@hotel-cimes.ch")))
                .hasMessageContaining("ne plus être contacté");
    }

    @Test
    void blocageManuelParAdresse() {
        prospects.bloquer(null, "Info@Chalet.ch", Prospects.STOP);
        prospects.bloquer(null, "info@chalet.ch", Prospects.STOP);
        assertThat(prospects.nePlusContacter()).hasSize(1);
        assertThat(prospects.bloque(null, "info@chalet.ch")).isTrue();
        assertThatThrownBy(() -> prospects.bloquer(" ", null, Prospects.STOP)).hasMessageContaining("Indiquez");
    }

    @Test
    void statutsAuChoix() {
        long id = prospects.ajouter(hotel("Hôtel des Cimes", null, null));
        assertThat(prospects.changerStatut(id, Prospects.RETENU)).isTrue();
        assertThat(prospects.compteurs()).containsEntry(Prospects.RETENU, 1L).containsEntry(Prospects.A_ETUDIER, 0L);
        assertThatThrownBy(() -> prospects.changerStatut(id, "envoyé")).hasMessageContaining("inconnu");
    }

    @Test
    void importCsvLigneParLigne() throws Exception {
        prospects.bloquer("bloque.ch", null, Prospects.REFUS);
        String csv = "\uFEFFnom;ville;canton;langue;site;courriel;chambres;restaurant;note\n"
                + "Hôtel A;Sion;VS;fr;hotel-a.ch;info@hotel-a.ch;40;oui;\"note; avec point-virgule\"\n"
                + "Hôtel A bis;Sion;VS;fr;www.hotel-a.ch;;;;\n"
                + "Hôtel Bloqué;Sion;VS;fr;bloque.ch;;;;\n"
                + "Hôtel C;Sion;XX;fr;;;;;\n"
                + "\n"
                + "Hôtel D;Bulle;FR;fr;;;1'200;non;\n";
        var b = prospects.importer(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
        assertThat(b.ajoutes()).isEqualTo(2);
        assertThat(b.ignores()).hasSize(2);
        assertThat(b.erreurs()).singleElement().asString().contains("ligne 5").contains("canton inconnu");
        var a = prospects.tous(null).stream().filter(p -> p.nom().equals("Hôtel A")).findFirst().orElseThrow();
        assertThat(a.note()).isEqualTo("note; avec point-virgule");
        assertThat(a.source()).isEqualTo(Prospects.IMPORT);
        var d = prospects.tous(null).stream().filter(p -> p.nom().equals("Hôtel D")).findFirst().orElseThrow();
        assertThat(d.chambres()).isEqualTo(1200);
        assertThat(d.restaurant()).isFalse();
    }

    @Test
    void importSansColonneNom() {
        assertThatThrownBy(() -> prospects.importer(new ByteArrayInputStream("ville,site\nSion,x.ch\n".getBytes(StandardCharsets.UTF_8))))
                .hasMessageContaining("nom");
    }
}
