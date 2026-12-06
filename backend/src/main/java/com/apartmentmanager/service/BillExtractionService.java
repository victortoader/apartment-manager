package com.apartmentmanager.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.DocumentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.DocumentFormat;
import software.amazon.awssdk.services.bedrockruntime.model.DocumentSource;
import software.amazon.awssdk.services.bedrockruntime.model.ImageBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ImageFormat;
import software.amazon.awssdk.services.bedrockruntime.model.ImageSource;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Classifies an uploaded billing document (bill or proof of payment) and reads its amount with
 * Amazon Nova 2 Lite on Bedrock. For a bill that is the amount still to be paid; for a proof it is the amount paid.
 */
@Service
public class BillExtractionService {

    private static final Logger log = LoggerFactory.getLogger(BillExtractionService.class);

    /** Bedrock Converse accepts at most 4.5 MB per document or image. */
    static final long MAX_BYTES = 4_500_000L;

    public static final String OTHER_BILL_TYPE = "Other Payments";

    private static final Set<String> CURRENCIES = Set.of("EUR", "RON", "USD", "GBP", "CHF");

    private final boolean enabled;
    private final String modelId;
    private final String region;
    private final ObjectMapper mapper = new ObjectMapper();
    private volatile BedrockRuntimeClient client;

    public BillExtractionService(
            @Value("${app.bedrock.enabled:true}") boolean enabled,
            @Value("${app.bedrock.model-id:eu.amazon.nova-2-lite-v1:0}") String modelId,
            @Value("${app.bedrock.region:}") String region) {
        this.enabled = enabled;
        this.modelId = modelId;
        this.region = region;
    }

    public ExtractionResult analyze(Path filePath, String contentType) throws IOException {
        if (!enabled) {
            throw new IOException("Bedrock extraction is disabled (app.bedrock.enabled=false)");
        }
        if (Files.size(filePath) > MAX_BYTES) {
            throw new IOException("File is larger than the 4.5 MB Bedrock limit");
        }
        byte[] data = Files.readAllBytes(filePath);
        ContentBlock file = fileBlock(data, contentType, filePath.getFileName().toString());

        Message message = Message.builder()
                .role(ConversationRole.USER)
                .content(file, ContentBlock.fromText(PROMPT))
                .build();

        ConverseResponse response = client().converse(r -> r
                .modelId(modelId)
                .messages(message)
                .inferenceConfig(c -> c.maxTokens(512).temperature(0f)));

        String text = response.output().message().content().stream()
                .filter(b -> b.text() != null)
                .map(ContentBlock::text)
                .reduce("", String::concat);
        log.info("Bedrock answer for {}: {}", filePath.getFileName(), text);
        return parse(text);
    }

    public static final String PROMPT = "You are reading a document uploaded for a rented apartment. "
            + "First classify it: \"bill\" = an invoice or bill that the tenant still has to pay "
            + "(invoice, Rechnung, factură, facture, fattura, maintenance or utility statement with an amount due); "
            + "\"proof\" = proof that a payment was already made (bank transfer confirmation, payment receipt, "
            + "Überweisung, ordin de plată, chitanță, extras de cont showing the debit); "
            + "\"unknown\" = you cannot tell. An invoice that is stamped as paid is still a \"bill\". "
            + "Then extract the amount: for a bill the total amount that NEEDS TO BE PAID "
            + "(the amount due / payable total, not a subtotal, VAT line or previous balance); "
            + "for a proof the amount that was PAID. The document may be in Romanian, German, English, French or Italian. "
            + "Also decide what the document is for, from its content (issuer, line items, wording): "
            + "\"maintenance\" = the monthly building maintenance / common costs charged by the owners' association or "
            + "building administration (întreținere, cotă de întreținere, asociația de proprietari, fond de rulment, "
            + "Hausgeld, Nebenkosten, Betriebskosten, charges de copropriété, spese condominiali); "
            + "\"electricity\" = an electricity supplier's invoice (energie electrică, curent electric, Strom, "
            + "Stromrechnung, électricité, energia elettrica, kWh consumption); "
            + "\"internet\" = a TV, internet or phone subscription (abonament internet, TV, telefonie, Digi, RCS & RDS, "
            + "Vodafone, Orange, Telekom, Internet-Abonnement, abonnement TV/Internet, abbonamento TV/Internet); "
            + "\"other\" = anything else (gas, water, rent, repairs, fines, ...). "
            + "For a proof of payment, use what the payment was made for. "
            + "Reply with ONLY a JSON object, no markdown: "
            + "{\"documentType\": \"bill\" | \"proof\" | \"unknown\", "
            + "\"billType\": \"maintenance\" | \"electricity\" | \"internet\" | \"other\", "
            + "\"amount\": <positive number using a dot as decimal separator, or null if not found>, "
            + "\"currency\": \"<ISO 4217 code, e.g. EUR, RON, USD, CHF>\", "
            + "\"confidence\": <number between 0 and 1 for how sure you are about the amount and the type>}";

    public static ExtractionResult parse(String text) throws IOException {
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end < start) {
            throw new IOException("Bedrock answer contains no JSON");
        }
        JsonNode json;
        try {
            json = new ObjectMapper().readTree(text.substring(start, end + 1));
        } catch (RuntimeException e) {
            throw new IOException("Bedrock answer is not valid JSON", e);
        }
        String documentType = json.hasNonNull("documentType") ? json.get("documentType").asString().trim().toLowerCase(Locale.ROOT) : null;
        if (!"bill".equals(documentType) && !"proof".equals(documentType)) documentType = null;

        String billType = billTypeLabel(json.hasNonNull("billType") ? json.get("billType").asString() : null);

        JsonNode amountNode = json.get("amount");
        Double amount = (amountNode == null || !amountNode.isNumber()) ? null : Math.abs(amountNode.asDouble());

        String currency = json.hasNonNull("currency") ? json.get("currency").asString().trim().toUpperCase(Locale.ROOT) : null;
        if (currency == null || currency.isEmpty()) {
            currency = null;
        } else if (currency.equals("LEI") || currency.equals("LEU")) {
            currency = "RON";
        }

        double confidence = json.hasNonNull("confidence") && json.get("confidence").isNumber()
                ? Math.max(0.0, Math.min(1.0, json.get("confidence").asDouble()))
                : 0.5;
        if (amount == null) {
            return new ExtractionResult(documentType, billType, null, currency, Math.min(confidence, 0.3));
        }
        if (currency == null || !CURRENCIES.contains(currency)) {
            log.info("Unrecognised currency '{}', defaulting to EUR", currency);
            currency = currency == null ? "EUR" : currency;
        }
        return new ExtractionResult(documentType, billType, amount, currency, confidence);
    }

    /** Maps the model's bill type to the label stored on the billing document (the frontend maps these back to translations). */
    static String billTypeLabel(String raw) {
        if (raw == null) return OTHER_BILL_TYPE;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "maintenance" -> "Monthly Maintenance Fee";
            case "electricity" -> "Electricity Bill";
            case "internet" -> "Internet Subscription";
            default -> OTHER_BILL_TYPE;
        };
    }

    private static ContentBlock fileBlock(byte[] data, String contentType, String fileName) throws IOException {
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        String name = fileName.toLowerCase(Locale.ROOT);
        SdkBytes bytes = SdkBytes.fromByteArray(data);
        if (type.equals("application/pdf") || name.endsWith(".pdf")) {
            return ContentBlock.fromDocument(DocumentBlock.builder()
                    .format(DocumentFormat.PDF).name("document")
                    .source(DocumentSource.fromBytes(bytes)).build());
        }
        ImageFormat format;
        if (type.equals("image/png") || name.endsWith(".png")) format = ImageFormat.PNG;
        else if (type.equals("image/jpeg") || type.equals("image/jpg") || name.endsWith(".jpg") || name.endsWith(".jpeg")) format = ImageFormat.JPEG;
        else if (type.equals("image/webp") || name.endsWith(".webp")) format = ImageFormat.WEBP;
        else if (type.equals("image/gif") || name.endsWith(".gif")) format = ImageFormat.GIF;
        else throw new IOException("Unsupported file type for extraction: " + contentType);
        return ContentBlock.fromImage(ImageBlock.builder()
                .format(format).source(ImageSource.fromBytes(bytes)).build());
    }

    private BedrockRuntimeClient client() {
        BedrockRuntimeClient c = client;
        if (c == null) {
            synchronized (this) {
                if (client == null) {
                    var builder = BedrockRuntimeClient.builder();
                    // Blank region = use the AWS default chain (AWS_REGION, then ~/.aws/config)
                    if (region != null && !region.isBlank()) builder.region(Region.of(region));
                    client = builder.build();
                }
                c = client;
            }
        }
        return c;
    }

    /** documentType is "bill", "proof", or null when the model could not tell. */
    public record ExtractionResult(String documentType, String billType, Double amount, String currency, double confidence) {
        public String getDocumentType() { return documentType; }
        public String getBillType() { return billType; }
        public Double getAmount() { return amount; }
        public String getCurrency() { return currency; }
        public double getConfidence() { return confidence; }
    }
}
