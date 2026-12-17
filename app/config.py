"""Réglages lus dans les variables d'environnement (.env)."""
import os

# La clé ANTHROPIC_API_KEY est lue directement par le SDK Anthropic.
CLAUDE_MODEL = os.getenv("CLAUDE_MODEL", "claude-opus-5-5")
SEUIL_CONFIANCE = float(os.getenv("SEUIL_CONFIANCE", "0.80"))
DOSSIER_DOCUMENTS = os.getenv("DOSSIER_DOCUMENTS", "documents")
# V2 : base de données MySQL (vide = pas de base, comportement V1)
DATABASE_URL = os.getenv("DATABASE_URL", "")
