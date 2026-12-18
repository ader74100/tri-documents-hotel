-- Mêmes tables qu'en V2 : une base V2 existante est reprise telle quelle.
CREATE TABLE IF NOT EXISTS documents (
    id INTEGER NOT NULL AUTO_INCREMENT,
    fichier VARCHAR(255) NOT NULL,
    type VARCHAR(30) NOT NULL,
    statut VARCHAR(20) NOT NULL,
    motifs JSON NOT NULL,
    fournisseur VARCHAR(255),
    date_document DATE,
    numero VARCHAR(100),
    montant_ht NUMERIC(12, 2),
    montant_tva NUMERIC(12, 2),
    montant_ttc NUMERIC(12, 2),
    iban VARCHAR(34),
    montant_qr NUMERIC(12, 2),
    reference VARCHAR(40),
    validite DATE,
    date_reception DATE,
    fiche JSON,
    cree_le DATETIME,
    mis_a_jour_le DATETIME NOT NULL,
    retire_le DATETIME,
    provenance VARCHAR(30),
    courriel_id INTEGER,
    ouvert_le DATETIME,
    verifie_le DATETIME,
    verifie_commentaire VARCHAR(1000),
    PRIMARY KEY (id),
    UNIQUE (fichier)
);

CREATE TABLE IF NOT EXISTS lignes_offre (
    id INTEGER NOT NULL AUTO_INCREMENT,
    document_id INTEGER NOT NULL,
    position INTEGER NOT NULL,
    designation VARCHAR(500) NOT NULL,
    quantite NUMERIC(12, 3),
    prix NUMERIC(12, 2),
    PRIMARY KEY (id),
    FOREIGN KEY (document_id) REFERENCES documents (id) ON DELETE CASCADE
);

-- Journal de chaque document (étape 5) : reçu, trié, lu, vérifié, classé à la main. Jamais effacé.
CREATE TABLE IF NOT EXISTS journal (
    id INTEGER NOT NULL AUTO_INCREMENT,
    document_id INTEGER NOT NULL,
    le DATETIME NOT NULL,
    evenement VARCHAR(50) NOT NULL,
    par VARCHAR(30) NOT NULL,
    detail VARCHAR(1000),
    PRIMARY KEY (id)
);

-- Comptes de connexion au site (mot de passe haché avec BCrypt). Le premier est créé à l'installation.
CREATE TABLE IF NOT EXISTS utilisateurs (
    id INTEGER NOT NULL AUTO_INCREMENT,
    identifiant VARCHAR(100) NOT NULL,
    mot_de_passe VARCHAR(100) NOT NULL,
    cree_le DATETIME NOT NULL,
    PRIMARY KEY (id),
    UNIQUE (identifiant)
);

-- E-mails relevés dans la boîte mail générique (un par message, jamais effacé)
CREATE TABLE IF NOT EXISTS courriels (
    id INTEGER NOT NULL AUTO_INCREMENT,
    message_id VARCHAR(255),
    expediteur VARCHAR(255),
    sujet VARCHAR(500),
    envoye_le DATETIME,
    releve_le DATETIME NOT NULL,
    pieces_jointes VARCHAR(2000),
    PRIMARY KEY (id)
);

-- Règles de la maison ajoutées aux consignes données à Claude (page Administration > Règles).
-- Jamais effacées : une règle retirée garde sa date de désactivation.
CREATE TABLE IF NOT EXISTS regles (
    id INTEGER NOT NULL AUTO_INCREMENT,
    texte VARCHAR(1000) NOT NULL,
    portee VARCHAR(20) NOT NULL,
    cree_le DATETIME NOT NULL,
    desactive_le DATETIME,
    PRIMARY KEY (id)
);

-- Sessions de connexion gardées en base : elles survivent au remplacement du pod de l'app.
CREATE TABLE IF NOT EXISTS SPRING_SESSION (
    PRIMARY_ID CHAR(36) NOT NULL,
    SESSION_ID CHAR(36) NOT NULL,
    CREATION_TIME BIGINT NOT NULL,
    LAST_ACCESS_TIME BIGINT NOT NULL,
    MAX_INACTIVE_INTERVAL INT NOT NULL,
    EXPIRY_TIME BIGINT NOT NULL,
    PRINCIPAL_NAME VARCHAR(100),
    CONSTRAINT SPRING_SESSION_PK PRIMARY KEY (PRIMARY_ID),
    UNIQUE KEY SPRING_SESSION_IX1 (SESSION_ID),
    KEY SPRING_SESSION_IX2 (EXPIRY_TIME),
    KEY SPRING_SESSION_IX3 (PRINCIPAL_NAME)
);

CREATE TABLE IF NOT EXISTS SPRING_SESSION_ATTRIBUTES (
    SESSION_PRIMARY_ID CHAR(36) NOT NULL,
    ATTRIBUTE_NAME VARCHAR(200) NOT NULL,
    ATTRIBUTE_BYTES MEDIUMBLOB NOT NULL,
    CONSTRAINT SPRING_SESSION_ATTRIBUTES_PK PRIMARY KEY (SESSION_PRIMARY_ID, ATTRIBUTE_NAME),
    CONSTRAINT SPRING_SESSION_ATTRIBUTES_FK FOREIGN KEY (SESSION_PRIMARY_ID) REFERENCES SPRING_SESSION(PRIMARY_ID) ON DELETE CASCADE
);

-- Propositions des agents (« À vérifier », courriel) : jamais appliquées sans validation de l'utilisateur.
CREATE TABLE IF NOT EXISTS propositions_agent (
    id INTEGER NOT NULL AUTO_INCREMENT,
    document_id INTEGER NOT NULL,
    agent VARCHAR(30) NOT NULL,
    cree_le DATETIME NOT NULL,
    diagnostic VARCHAR(2000),
    corrections JSON,
    action_conseillee VARCHAR(40),
    confiance DOUBLE,
    etapes JSON,
    statut VARCHAR(20) NOT NULL,
    decide_le DATETIME,
    jetons_entree BIGINT,
    jetons_sortie BIGINT,
    destinataire VARCHAR(255),
    objet VARCHAR(500),
    corps VARCHAR(8000),
    envoye_le DATETIME,
    PRIMARY KEY (id),
    FOREIGN KEY (document_id) REFERENCES documents (id) ON DELETE CASCADE
);
