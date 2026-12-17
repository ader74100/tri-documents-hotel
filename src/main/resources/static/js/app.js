// Une ligne de tableau cliquable ouvre la fiche du document.
document.querySelectorAll("tr[data-href]").forEach(function (tr) {
  tr.addEventListener("click", function () { location.href = tr.dataset.href; });
});
