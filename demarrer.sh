#!/bin/bash
# Démarrage du conteneur : rend le dossier des documents accessible à l'utilisateur « hotel »
# (les sous-dossiers ont pu être créés par root avec une ancienne version), puis lance
# l'application SANS les droits root.
set -e
if [ "$(id -u)" = "0" ]; then
  mkdir -p /srv/documents /srv/sauvegardes
  chown -R hotel:hotel /srv/documents /srv/sauvegardes 2>/dev/null || true
  if ! setpriv --reuid=hotel --regid=hotel --init-groups test -w /srv/documents \
     || ! setpriv --reuid=hotel --regid=hotel --init-groups test -w /srv/sauvegardes \
     || find /srv/documents -type d ! -user hotel -print -quit 2>/dev/null | grep -q .; then
    # disque monté qui refuse chown (ex. dossier Windows) : droits d'écriture pour tous
    chmod -R a+rwX /srv/documents /srv/sauvegardes 2>/dev/null || true
  fi
  exec setpriv --reuid=hotel --regid=hotel --init-groups java -jar /srv/app.jar "$@"
fi
exec java -jar /srv/app.jar "$@"
