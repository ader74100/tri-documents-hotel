// Visite guidée du site (Driver.js, servi par le site lui-même : compatible avec la CSP).
// La visite passe d'une page à l'autre : l'étape en cours est gardée dans sessionStorage.
// Elle ne fait que montrer : aucun bouton n'est cliqué, aucun appel à Claude n'est lancé.
(function () {
  "use strict";
  var CLE = "bf-ia-demo";
  var CLE_SON = "bf-ia-demo-son";
  // narration : une voix par bulle (static/audio/demo/nNN.mp3, générées une fois avec ElevenLabs)
  var voix = new Audio();
  function sonActif() { return sessionStorage.getItem(CLE_SON) !== "non"; }
  function numeroVoix(numPage, index) {
    var n = index + 1;
    for (var i = 0; i < numPage; i++) n += PAGES[i].etapes.length;
    return (n < 10 ? "0" : "") + n;
  }
  function dire(numPage, index, bouton) {
    voix.pause();
    if (!sonActif()) return;
    voix.src = "/audio/demo/n" + numeroVoix(numPage, index) + ".mp3";
    // le navigateur peut refuser la lecture automatique sur une nouvelle page : le bouton reste là pour relancer
    voix.play().catch(function () { if (bouton) bouton.textContent = "▶ Écouter"; });
  }

  var PAGES = [
    { chemin: "/", etapes: [
      { popover: { title: "Bienvenue dans BF IA Les Creas", description: "Ce site trie et lit automatiquement les PDF qui arrivent à l'hôtel : factures, offres et courrier. Cette visite montre le circuit complet, de l'arrivée d'un document jusqu'à son contrôle." } },
      { element: ".onglets", popover: { title: "Les onglets métier", description: "Le travail de tous les jours : Arrivée (les documents qui entrent), Documents (factures, offres, courrier) et À vérifier (ce qu'un humain doit regarder).", side: "bottom" } },
      { element: ".tuiles", popover: { title: "Le tableau de bord", description: "Le nombre de documents par catégorie, et ceux qui attendent une vérification. Un clic sur une tuile ouvre la liste.", side: "bottom" } },
      { element: ".cote", popover: { title: "Pilotage et administration", description: "Dashboards Grafana, alertes Prometheus, n8n, technique, sauvegardes, règles… Cette barre est verrouillée : il faut ressaisir son mot de passe pour l'ouvrir, pendant 30 minutes.", side: "right" } }
    ] },
    { chemin: "/boite-de-reception", etapes: [
      { element: "h1", popover: { title: "1. Les documents arrivent", description: "Un PDF peut arriver par e-mail, par dépôt sur le site, par un dossier surveillé, ou être généré pour les tests." } },
      { element: ".carte:nth-of-type(1)", popover: { title: "La boîte mail", description: "Le site relève la boîte documents@ et enregistre chaque pièce jointe PDF." } },
      { element: ".carte:nth-of-type(2)", popover: { title: "Le dépôt à la main", description: "On peut aussi glisser des PDF directement ici." } },
      { element: ".carte:nth-of-type(3)", popover: { title: "2. Claude trie", description: "Claude classe chaque PDF : facture, offre ou courrier. En dessous de 80 % de confiance, le document part dans « À trier à la main ». C'est toujours une personne qui lance ce traitement." } }
    ] },
    { chemin: "/factures", etapes: [
      { element: "h1", popover: { title: "3. La lecture des factures", description: "Le QR-code suisse est lu sans IA (IBAN, montant, référence). Claude lit le reste : fournisseur, date, numéro, HT, TVA et TTC." } },
      { element: "table.liste", popover: { title: "Les factures lues", description: "Chaque ligne s'ouvre sur sa fiche, avec le PDF à côté des données extraites. Le statut dit si tout est cohérent.", side: "top" } }
    ] },
    { chemin: "/a-verifier", etapes: [
      { element: "h1", popover: { title: "4. Les contrôles automatiques", description: "Un document passe ici quand quelque chose cloche : montant du QR différent du total, QR sans montant, HT + TVA ≠ TTC, offre expirée, champ manquant, montant élevé…" } },
      { element: "main", popover: { title: "L'humain garde la main", description: "Personne ne valide à la place de l'utilisateur : l'agent « À vérifier » propose une explication, et c'est la personne qui décide." } }
    ] },
    { chemin: "/suivi", etapes: [
      { element: "h1", popover: { title: "5. Le suivi en direct", description: "Pendant un traitement lancé par n8n, chaque fichier apparaît ici en temps réel, avec son étape et sa durée." } },
      { popover: { title: "Fin de la visite", description: "Le circuit : arrivée → tri par Claude → lecture → contrôles → vérification humaine. Tout tourne sur ce PC dans Kubernetes, avec supervision, alertes et sauvegarde chaque soir." } }
    ] }
  ];

  function indexPage() {
    for (var i = 0; i < PAGES.length; i++) if (PAGES[i].chemin === location.pathname) return i;
    return -1;
  }

  function arreter() { sessionStorage.removeItem(CLE); }

  function lancer(numPage) {
    var page = PAGES[numPage];
    var derniere = numPage === PAGES.length - 1;
    var etapes = page.etapes.map(function (e) {
      var copie = { popover: Object.assign({}, e.popover) };
      // une étape dont la zone n'existe pas (liste vide…) s'affiche au centre de l'écran
      if (e.element && document.querySelector(e.element)) copie.element = e.element;
      return copie;
    });
    var d = window.driver.js.driver({
      showProgress: true,
      progressText: "Page " + (numPage + 1) + "/" + PAGES.length + " · {{current}}/{{total}}",
      nextBtnText: "Suivant",
      prevBtnText: "Précédent",
      doneBtnText: derniere ? "Terminer" : "Page suivante",
      allowClose: true,
      steps: etapes,
      onPopoverRender: function (popover, opts) {
        var index = opts.state.activeIndex;
        var bouton = document.createElement("button");
        bouton.type = "button";
        bouton.className = "demo-son";
        bouton.textContent = sonActif() ? "🔊 Son" : "🔇 Muet";
        bouton.title = "Couper ou remettre la voix";
        bouton.addEventListener("click", function () {
          if (bouton.textContent.indexOf("Écouter") >= 0) { sessionStorage.setItem(CLE_SON, "oui"); }
          else { sessionStorage.setItem(CLE_SON, sonActif() ? "non" : "oui"); }
          bouton.textContent = sonActif() ? "🔊 Son" : "🔇 Muet";
          if (sonActif()) dire(numPage, index, bouton); else voix.pause();
        });
        popover.footerButtons.insertBefore(bouton, popover.footerButtons.firstChild);
        dire(numPage, index, bouton);
      },
      onNextClick: function () {
        voix.pause();
        if (d.hasNextStep()) { d.moveNext(); return; }
        if (derniere) { arreter(); d.destroy(); return; }
        sessionStorage.setItem(CLE, String(numPage + 1));
        location.href = PAGES[numPage + 1].chemin;
      },
      onPrevClick: function () { voix.pause(); d.movePrevious(); },
      onCloseClick: function () { voix.pause(); arreter(); d.destroy(); }
    });
    d.drive();
  }

  document.addEventListener("DOMContentLoaded", function () {
    var bouton = document.getElementById("demo-lancer");
    if (bouton) bouton.addEventListener("click", function () {
      sessionStorage.setItem(CLE, "0");
      if (location.pathname === "/") lancer(0); else location.href = "/";
    });
    var enCours = sessionStorage.getItem(CLE);
    if (enCours === null || !window.driver) return;
    var attendue = parseInt(enCours, 10);
    if (indexPage() === attendue) lancer(attendue);
    else arreter(); // l'utilisateur est parti ailleurs : la visite s'arrête
  });
})();
