package ch.hotel.tri.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaBase64PdfSource;
import com.anthropic.models.beta.messages.BetaContentBlockParam;
import com.anthropic.models.beta.messages.BetaJsonOutputFormat;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaRequestDocumentBlock;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.BetaTextBlockParam;
import com.anthropic.models.beta.messages.MessageCreateParams;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Claude via le SDK officiel anthropic-java. La clé est lue dans ANTHROPIC_API_KEY (fichier .env).
 * Si Claude refuse pour une raison de sécurité, l'API relance la demande sur un modèle de repli
 * (fallbacks « default », beta server-side-fallback-2026-07-01).
 */
@Component
public class ClaudeAnthropic implements Claude {

    private final String modele;
    private final String cle;
    private AnthropicClient client;

    public ClaudeAnthropic(@Value("${tri.claude.modele}") String modele,
                           @Value("${ANTHROPIC_API_KEY:}") String cle) {
        this.modele = modele;
        this.cle = cle;
    }

    @Override
    public boolean configure() {
        return cle != null && !cle.isBlank() && !cle.startsWith("sk-ant-...");
    }

    private synchronized AnthropicClient client() {
        if (!configure()) {
            throw new ClaudeException("clé ANTHROPIC_API_KEY absente du fichier .env");
        }
        if (client == null) {
            client = AnthropicOkHttpClient.builder().apiKey(cle).build();
        }
        return client;
    }

    @Override
    public String json(String consigne, byte[] pdf, Map<String, Object> schema, String effort, long maxTokens) {
        List<BetaContentBlockParam> contenu = new ArrayList<>();
        if (pdf != null) {
            contenu.add(BetaContentBlockParam.ofDocument(BetaRequestDocumentBlock.builder()
                    .source(BetaBase64PdfSource.builder().data(Base64.getEncoder().encodeToString(pdf)).build())
                    .build()));
        }
        contenu.add(BetaContentBlockParam.ofText(BetaTextBlockParam.builder().text(consigne).build()));

        BetaJsonOutputFormat.Schema.Builder s = BetaJsonOutputFormat.Schema.builder();
        schema.forEach((k, v) -> s.putAdditionalProperty(k, JsonValue.from(v)));

        MessageCreateParams params = MessageCreateParams.builder()
                .model(modele)
                .maxTokens(maxTokens)
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault()
                .outputConfig(BetaOutputConfig.builder()
                        .effort(BetaOutputConfig.Effort.of(effort))
                        .format(BetaJsonOutputFormat.builder().schema(s.build()).build())
                        .build())
                .addUserMessageOfContentBlockParams(contenu)
                .build();

        BetaMessage reponse;
        try {
            reponse = client().beta().messages().create(params);
        } catch (ClaudeException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ClaudeException("erreur API : " + e.getMessage(), e);
        }
        BetaStopReason arret = reponse.stopReason().orElse(null);
        if (BetaStopReason.REFUSAL.equals(arret)) {
            throw new ClaudeException("Claude a refusé de traiter ce document");
        }
        if (BetaStopReason.MAX_TOKENS.equals(arret)) {
            throw new ClaudeException("réponse de Claude coupée (max_tokens atteint)");
        }
        return reponse.content().stream()
                .flatMap(b -> b.text().stream())
                .map(BetaTextBlock::text)
                .findFirst()
                .orElseThrow(() -> new ClaudeException("aucun texte dans la réponse de Claude"));
    }
}
