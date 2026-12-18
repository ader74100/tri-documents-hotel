// Suivi en direct : relit /suivi/etat toutes les 2 secondes et refait les deux tableaux.
(function () {
  function cellule(tr, texte, classe) {
    var td = document.createElement("td");
    td.textContent = texte;
    if (classe) { td.className = classe; }
    tr.appendChild(td);
    return td;
  }

  function remplir(idCorps, idTable, idVide, lignes, faireLigne) {
    var corps = document.getElementById(idCorps);
    corps.replaceChildren();
    lignes.forEach(function (l) { corps.appendChild(faireLigne(l)); });
    document.getElementById(idTable).classList.toggle("cache", lignes.length === 0);
    document.getElementById(idVide).classList.toggle("cache", lignes.length > 0);
  }

  function rafraichir() {
    fetch("suivi/etat", { credentials: "same-origin", headers: { "Accept": "application/json" } })
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (etat) {
        if (!etat) { return; }
        remplir("en-cours", "table-en-cours", "aucun-en-cours", etat.enCours, function (e) {
          var tr = document.createElement("tr");
          var td = cellule(tr, "");
          var fort = document.createElement("strong");
          fort.textContent = e.fichier;
          td.appendChild(fort);
          cellule(tr, e.etape);
          cellule(tr, e.depuis, "horodatage");
          cellule(tr, e.secondes + " s", "num");
          return tr;
        });
        remplir("termines", "table-termines", "aucun-termine", etat.termines, function (t) {
          var tr = document.createElement("tr");
          cellule(tr, t.debut, "horodatage");
          cellule(tr, t.fichier);
          cellule(tr, t.etape);
          cellule(tr, t.secondes + " s", "num");
          cellule(tr, t.resultat, t.erreur ? "faux" : "resultat");
          return tr;
        });
      })
      .catch(function () { /* site en redémarrage : on réessaie au prochain tour */ });
  }

  setInterval(rafraichir, 2000);
})();
