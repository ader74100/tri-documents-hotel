#!/bin/sh
# Démarrage de n8n dans Kubernetes : même logique que dans docker-compose.yml.
# N8N_PROJET_ID : projet personnel du compte n8n (vide = import sans propriétaire indiqué).
projet=${N8N_PROJET_ID:+--projectId=$N8N_PROJET_ID}
# identifiant « Header Auth » X-Api-Jeton recréé à chaque démarrage depuis API_JETON
cred=/tmp/jeton-api.json
umask 077
printf '[{"id":"JetonApi01","name":"Jeton API application","type":"httpHeaderAuth","data":{"name":"X-Api-Jeton","value":"%s"}}]' "$API_JETON" > $cred
n8n import:credentials --input=$cred $projet || true
rm -f $cred
marque=/home/node/.n8n/importe-$(cat /workflows/*.json | md5sum | cut -c1-12)-${N8N_PROJET_ID:-aucun}
if [ ! -f "$marque" ]; then
  n8n import:workflow --separate --input=/workflows/ $projet && touch "$marque"
  for id in TraiterUnPdf01 TraitementDocs01; do
    n8n update:workflow --id=$id --active=true || n8n publish:workflow --id=$id || true
  done
fi
exec n8n start
