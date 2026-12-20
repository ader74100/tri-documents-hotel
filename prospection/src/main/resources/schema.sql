-- Une fiche par hôtel à contacter : seulement des informations publiques de l'hôtel (nLPD : proportionnalité).
-- Rien n'est envoyé sans le clic de l'utilisateur. Un STOP efface la fiche ; seul reste l'hôtel dans ne_plus_contacter.
CREATE TABLE IF NOT EXISTS prospects (
    id INTEGER NOT NULL AUTO_INCREMENT,
    nom VARCHAR(255) NOT NULL,
    ville VARCHAR(100),
    canton VARCHAR(2),
    langue VARCHAR(2),
    site VARCHAR(255),
    domaine VARCHAR(255),
    courriel VARCHAR(255),
    chambres INTEGER,
    restaurant BOOLEAN,
    note VARCHAR(1000),
    source VARCHAR(20) NOT NULL,
    statut VARCHAR(20) NOT NULL,
    cree_le TIMESTAMP NOT NULL,
    mis_a_jour_le TIMESTAMP NOT NULL,
    PRIMARY KEY (id)
);

-- Hôtels qui ont refusé ou répondu STOP : on ne leur écrit plus jamais. Jamais effacée.
CREATE TABLE IF NOT EXISTS ne_plus_contacter (
    id INTEGER NOT NULL AUTO_INCREMENT,
    domaine VARCHAR(255),
    courriel VARCHAR(255),
    motif VARCHAR(30) NOT NULL,
    le TIMESTAMP NOT NULL,
    PRIMARY KEY (id)
);
