// Visites guidées du site (Driver.js, servi par le site lui-même : compatible avec la CSP).
// Une visite passe d'une page à l'autre : la visite et la page en cours sont gardées dans sessionStorage.
// Elle ne fait que montrer : aucun bouton n'est cliqué, aucun appel à Claude n'est lancé.
// Narration : une voix par bulle, static/audio/demo/<dossier>nNN.mp3, générées une fois avec ElevenLabs.
(function () {
  "use strict";
  var CLE = "bf-ia-demo";
  var CLE_SON = "bf-ia-demo-son";
  var voix = new Audio();

  function premiereFacture() {
    var ligne = document.querySelector("table.liste tr[data-href]");
    return ligne ? ligne.getAttribute("data-href") : null;
  }

  var VISITES = {
    site: {
      dossier: "",
      pages: [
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
      ]
    },
    facture: {
      dossier: "facture/",
      pages: [
        { chemin: "/boite-de-reception", etapes: [
          { element: "h1", popover: { title: "Le trajet d'une facture", description: "Tout commence ici, dans la boîte de réception : le fournisseur envoie sa facture en PDF à l'adresse e-mail des documents de l'hôtel." } },
          { element: ".carte:nth-of-type(1)", popover: { title: "1. Relever la boîte mail", description: "Chaque pièce jointe PDF est enregistrée, avec l'expéditeur et le sujet de l'e-mail." } },
          { element: ".carte:nth-of-type(3)", popover: { title: "2. Claude trie", description: "Claude lit le PDF et décide : facture, offre ou courrier, avec sa confiance. Sous 80 %, le document attend une personne dans « À trier à la main »." } }
        ] },
        { chemin: "/factures", etapes: [
          { element: "h1", popover: { title: "3. Rangée dans les factures", description: "Reconnue comme facture, elle est rangée ici avec les autres. Il reste à la lire." } },
          { element: "table.liste", popover: { title: "La liste des factures", description: "Une ligne par facture : fournisseur, date, montant et statut. Ouvrons la première.", side: "top" } }
        ], suivante: premiereFacture },
        { chemin: /^\/documents\/\d+$/, etapes: [
          { element: ".grille-fiche .carte:nth-of-type(2)", popover: { title: "4. Le QR-code, lu sans IA", description: "IBAN, montant et référence de paiement sont lus directement dans le QR suisse : ces données sont sûres." } },
          { element: ".grille-fiche .carte:nth-of-type(1)", popover: { title: "5. Claude lit le reste", description: "Fournisseur, date, numéro, hors taxes, TVA et total. Le PDF reste disponible pour comparer." } },
          { element: "h1", popover: { title: "6. Les contrôles", description: "Le montant du QR doit être égal au total, et HT + TVA aussi. Si quelque chose cloche, la facture passe « à vérifier »." } }
        ] },
        { chemin: "/a-verifier", etapes: [
          { element: "h1", popover: { title: "7. Une personne vérifie", description: "L'agent « À vérifier » peut proposer une explication ou une correction, et l'agent courriel un brouillon de réponse au fournisseur." } },
          { popover: { title: "Fin du trajet", description: "La personne valide, corrige ou refuse : rien n'est payé ni envoyé sans elle. Chaque étape reste tracée dans le journal de la facture." } }
        ] }
      ]
    }
  };

  function sonActif() { return sessionStorage.getItem(CLE_SON) !== "non"; }
  function numeroVoix(visite, numPage, index) {
    var n = index + 1;
    for (var i = 0; i < numPage; i++) n += visite.pages[i].etapes.length;
    return (n < 10 ? "0" : "") + n;
  }
  function dire(visite, numPage, index, bouton) {
    voix.pause();
    if (!sonActif()) return;
    voix.src = "/audio/demo/" + visite.dossier + "n" + numeroVoix(visite, numPage, index) + ".mp3";
    // le navigateur peut refuser la lecture automatique sur une nouvelle page : le bouton reste là pour relancer
    voix.play().catch(function () { if (bouton) bouton.textContent = "▶ Écouter"; });
  }

  function correspond(page) {
    return typeof page.chemin === "string" ? location.pathname === page.chemin : page.chemin.test(location.pathname);
  }
  function arreter() { sessionStorage.removeItem(CLE); }

  // adresse de la page suivante ; une page sans adresse possible (aucune facture…) est sautée
  function allerA(nom, numPage) {
    var pages = VISITES[nom].pages;
    var adresse = pages[numPage].suivante ? pages[numPage].suivante() : null;
    var suivante = numPage + 1;
    if (!adresse) {
      while (suivante < pages.length && typeof pages[suivante].chemin !== "string") suivante++;
      if (suivante >= pages.length) return false;
      adresse = pages[suivante].chemin;
    }
    sessionStorage.setItem(CLE, nom + ":" + suivante);
    location.href = adresse;
    return true;
  }

  function lancer(nom, numPage) {
    var visite = VISITES[nom];
    var page = visite.pages[numPage];
    var derniere = numPage === visite.pages.length - 1;
    var etapes = page.etapes.map(function (e) {
      var copie = { popover: Object.assign({}, e.popover) };
      // une étape dont la zone n'existe pas (liste vide…) s'affiche au centre de l'écran
      if (e.element && document.querySelector(e.element)) copie.element = e.element;
      return copie;
    });
    var d = window.driver.js.driver({
      showProgress: true,
      progressText: "Page " + (numPage + 1) + "/" + visite.pages.length + " · {{current}}/{{total}}",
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
          if (sonActif()) dire(visite, numPage, index, bouton); else voix.pause();
        });
        popover.footerButtons.insertBefore(bouton, popover.footerButtons.firstChild);
        dire(visite, numPage, index, bouton);
      },
      onNextClick: function () {
        voix.pause();
        if (d.hasNextStep()) { d.moveNext(); return; }
        if (derniere || !allerA(nom, numPage)) { arreter(); d.destroy(); }
      },
      onPrevClick: function () { voix.pause(); d.movePrevious(); },
      onCloseClick: function () { voix.pause(); arreter(); d.destroy(); }
    });
    d.drive();
  }

  function demarrer(nom) {
    var premiere = VISITES[nom].pages[0].chemin;
    sessionStorage.setItem(CLE, nom + ":0");
    if (location.pathname === premiere) lancer(nom, 0); else location.href = premiere;
  }

  document.addEventListener("DOMContentLoaded", function () {
    document.querySelectorAll("[data-demo]").forEach(function (b) {
      b.addEventListener("click", function () { demarrer(b.getAttribute("data-demo")); });
    });
    var enCours = sessionStorage.getItem(CLE);
    if (enCours === null || !window.driver) return;
    var morceaux = enCours.split(":");
    var nom = morceaux[0], numPage = parseInt(morceaux[1], 10);
    var visite = VISITES[nom];
    if (visite && visite.pages[numPage] && correspond(visite.pages[numPage])) lancer(nom, numPage);
    else arreter(); // l'utilisateur est parti ailleurs : la visite s'arrête
  });
})();
