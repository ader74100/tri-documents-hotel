package ch.hotel.tri.claude;

import java.util.List;

/**
 * Fin d'une boucle d'agent.
 * @param reponse   paramètres JSON de l'outil final (la proposition de l'agent)
 * @param etapes    ce que l'agent a fait, outil par outil (affiché à l'utilisateur)
 */
public record ResultatAgent(String reponse, List<String> etapes, long jetonsEntree, long jetonsSortie) {
}
