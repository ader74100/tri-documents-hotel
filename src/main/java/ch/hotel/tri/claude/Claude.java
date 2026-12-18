package ch.hotel.tri.claude;

import java.util.Map;

/**
 * Appel à Claude, commun aux étapes 2, 3 et 4 : envoyer un contenu et recevoir un JSON
 * imposé par un schéma (structured outputs). Interface pour pouvoir la remplacer dans les tests.
 */
public interface Claude {

    /**
     * @param consigne texte envoyé à Claude (instructions + texte du document)
     * @param pdf      le PDF à joindre, ou null pour n'envoyer que du texte
     * @param schema   schéma JSON imposé à la réponse
     * @param effort   low, medium ou high
     * @return la réponse JSON (texte brut)
     * @throws ClaudeException si Claude refuse, si la réponse est coupée ou si l'API est en erreur
     */
    String json(String consigne, byte[] pdf, Map<String, Object> schema, String effort, long maxTokens);

    /**
     * Boucle d'agent : Claude appelle les outils autant que nécessaire (au plus toursMax fois), puis termine
     * en appelant l'outil final, dont les paramètres sont la réponse.
     * @throws ClaudeException si Claude refuse, s'arrête sans appeler l'outil final ou dépasse toursMax
     */
    default ResultatAgent agent(String consigne, byte[] pdf, java.util.List<OutilAgent> outils, OutilAgent fin,
                                String effort, int toursMax) {
        throw new ClaudeException("agent non disponible");
    }

    /** Vrai si une clé API est configurée. */
    boolean configure();
}
