package ch.hotel.tri.claude;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Un outil que Claude peut appeler pendant une boucle d'agent.
 * @param proprietes schéma JSON de chaque paramètre (nom → schéma)
 * @param executer   exécute l'outil avec les paramètres reçus et renvoie un texte (souvent du JSON)
 */
public record OutilAgent(String nom, String description, Map<String, Object> proprietes, List<String> obligatoires,
                         Function<Map<String, Object>, String> executer) {
}
