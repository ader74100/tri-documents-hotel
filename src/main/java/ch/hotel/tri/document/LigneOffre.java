package ch.hotel.tri.document;

import java.math.BigDecimal;

/** Une ligne d'offre : désignation, quantité, prix (= montant de la ligne). */
public record LigneOffre(int position, String designation, BigDecimal quantite, BigDecimal prix) {
}
