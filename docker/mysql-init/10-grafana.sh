#!/bin/sh
# Utilisateur MySQL en lecture seule pour Grafana (exécuté à la création de la base).
# Sur une base existante, lancer une fois :
#   docker compose exec mysql sh /docker-entrypoint-initdb.d/10-grafana.sh
mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE USER IF NOT EXISTS 'grafana'@'%' IDENTIFIED BY '$GRAFANA_MYSQL_MOT_DE_PASSE';
ALTER USER 'grafana'@'%' IDENTIFIED BY '$GRAFANA_MYSQL_MOT_DE_PASSE';
GRANT SELECT ON \`$MYSQL_DATABASE\`.* TO 'grafana'@'%';
FLUSH PRIVILEGES;
SQL
# Fuseaux horaires (pour CONVERT_TZ : l'application enregistre les heures en heure suisse)
mysql_tzinfo_to_sql /usr/share/zoneinfo 2>/dev/null | mysql -uroot -p"$MYSQL_ROOT_PASSWORD" mysql || true
# Utilisateur de supervision pour mysqld-exporter (état du serveur, aucune écriture)
mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE USER IF NOT EXISTS 'exporter'@'%' IDENTIFIED BY '$EXPORTER_MYSQL_MOT_DE_PASSE' WITH MAX_USER_CONNECTIONS 3;
ALTER USER 'exporter'@'%' IDENTIFIED BY '$EXPORTER_MYSQL_MOT_DE_PASSE';
GRANT PROCESS, REPLICATION CLIENT, SELECT ON *.* TO 'exporter'@'%';
FLUSH PRIVILEGES;
SQL
