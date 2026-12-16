"""Appel à Claude (API Anthropic), commun aux modules 1, 2 et 3.

Une seule fonction : envoyer un contenu à Claude et recevoir un JSON imposé par un schéma
(structured outputs : output_config.format). Si Claude refuse pour raison de sécurité, l'API
relance la même demande sur un modèle de repli (fallbacks "default").
"""
import json

import anthropic

from . import config

BETAS = ["server-side-fallback-2026-07-01"]


def nouveau_client() -> anthropic.Anthropic:
    # Lit ANTHROPIC_API_KEY dans l'environnement (fichier .env chargé par Docker).
    return anthropic.Anthropic()


def demander_json(contenu: list[dict], schema: dict, effort: str, max_tokens: int,
                  client=None) -> dict:
    client = client or nouveau_client()
    reponse = client.beta.messages.create(
        model=config.CLAUDE_MODEL,
        max_tokens=max_tokens,
        betas=BETAS,
        fallbacks="default",
        output_config={"effort": effort, "format": {"type": "json_schema", "schema": schema}},
        messages=[{"role": "user", "content": contenu}],
    )
    if reponse.stop_reason == "refusal":
        raise ValueError("Claude a refusé de traiter ce document")
    if reponse.stop_reason == "max_tokens":
        raise ValueError("réponse de Claude coupée (max_tokens atteint)")
    texte = next((b.text for b in reponse.content if b.type == "text"), None)
    if texte is None:
        raise ValueError("aucun texte dans la réponse de Claude")
    return json.loads(texte)


def bloc_pdf(pdf_b64: str) -> dict:
    return {"type": "document",
            "source": {"type": "base64", "media_type": "application/pdf", "data": pdf_b64}}


def nullable(type_: str, description: str = "") -> dict:
    """Champ qui peut valoir null (écrit avec anyOf, accepté par les structured outputs)."""
    champ = {"anyOf": [{"type": type_}, {"type": "null"}]}
    if description:
        champ["description"] = description
    return champ
