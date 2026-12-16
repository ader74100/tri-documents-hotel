"""Réglages lus dans les variables d'environnement (.env)."""
import os

OPENAI_API_KEY = os.getenv("OPENAI_API_KEY", "")
OPENAI_BASE_URL = os.getenv("OPENAI_BASE_URL", "https://api.openai.com/v1")
DECISION_MODEL = os.getenv("DECISION_MODEL", "gpt-6-luna")
EXTRACTION_MODEL = os.getenv("EXTRACTION_MODEL", "gpt-6-luna")
SEUIL_CONFIANCE = float(os.getenv("SEUIL_CONFIANCE", "0.80"))
DOSSIER_DOCUMENTS = os.getenv("DOSSIER_DOCUMENTS", "documents")
