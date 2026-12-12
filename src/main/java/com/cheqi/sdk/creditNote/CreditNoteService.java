package com.cheqi.sdk.creditNote;

import com.cheqi.sdk.config.ObjectMapperConfig;
import com.cheqi.sdk.encryption.EncryptionService;
import com.cheqi.sdk.exceptions.CheqiSDKException;
import com.cheqi.sdk.http.CheqiApiClient;
import com.cheqi.sdk.http.RequestOptions;
import com.cheqi.sdk.http.exceptions.CheqiApiException;
import com.cheqi.sdk.matching.MatchingService;
import com.cheqi.sdk.models.generated.EncryptedCreditNoteEnvelope;
import com.cheqi.sdk.models.generated.EncryptedReceiptPayload;
import com.cheqi.sdk.receipt.MatchedDocument;
import com.cheqi.sdk.models.generated.IdentificationDetails;
import com.cheqi.sdk.models.generated.MatchedRecipient;
import com.cheqi.sdk.models.generated.ReceiptSubmissionResponse;
import com.cheqi.sdk.models.generated.RecipientResolutionResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Issues definitive credit-note values through the separate encrypted credit-note endpoint. */
public class CreditNoteService {
    private final CheqiApiClient apiClient;
    private final EncryptionService encryptionService;
    private final MatchingService matchingService;
    private final ObjectMapper objectMapper;

    public CreditNoteService(
            CheqiApiClient apiClient,
            EncryptionService encryptionService,
            MatchingService matchingService
    ) {
        this.apiClient = Objects.requireNonNull(apiClient, "apiClient cannot be null");
        this.encryptionService = Objects.requireNonNull(
                encryptionService,
                "encryptionService cannot be null"
        );
        this.matchingService = Objects.requireNonNull(matchingService, "matchingService cannot be null");
        this.objectMapper = ObjectMapperConfig.getInstance();
    }

    /**
     * Serializes and encrypts the supplied definitive credit-note payload without calculations.
     * A typed generated payload can replace {@code Object} once that schema is public.
     */
    public CreditNoteResult issueCreditNote(
            IdentificationDetails identificationDetails,
            String parentCheqiReceiptId,
            Object creditNotePayload,
            UUID storeId,
            RequestOptions options
    ) throws CheqiSDKException {
        requireNonNull(identificationDetails, "identificationDetails");
        requireText(parentCheqiReceiptId, "parentCheqiReceiptId");
        requireNonNull(creditNotePayload, "creditNotePayload");

        try {
            RecipientResolutionResponse resolution = matchingService.matchCustomer(identificationDetails, options);
            validateDeviceRoute(resolution);

            String plaintextJson = creditNotePayload instanceof String
                    ? (String) creditNotePayload
                    : objectMapper.writeValueAsString(creditNotePayload);
            plaintextJson = MatchedDocument.withSupplierParty(plaintextJson, resolution.getSupplierParty());
            List<EncryptedReceiptPayload> deliveries = new ArrayList<>();
            for (MatchedRecipient recipient : resolution.getRecipients()) {
                deliveries.add(
                        encryptionService.encryptCreditNoteForRecipient(plaintextJson, recipient)
                );
            }

            EncryptedCreditNoteEnvelope envelope = new EncryptedCreditNoteEnvelope()
                    .matchId(resolution.getMatchId())
                    .storeId(storeId)
                    .parentCheqiReceiptId(parentCheqiReceiptId)
                    .deviceDeliveries(deliveries);
            ReceiptSubmissionResponse response = apiClient.submitEncryptedCreditNote(envelope, options);
            return CreditNoteResult.accepted(parentCheqiReceiptId, response);
        } catch (CheqiSDKException exception) {
            throw exception;
        } catch (CheqiApiException exception) {
            throw new CheqiSDKException(
                    "Credit-note submission failed: " + exception.getMessage(),
                    exception
            );
        } catch (Exception exception) {
            throw new CheqiSDKException(
                    "Credit-note processing failed: " + exception.getMessage(),
                    exception
            );
        }
    }

    public CreditNoteResult issueCreditNote(
            IdentificationDetails identificationDetails,
            String parentCheqiReceiptId,
            Object creditNotePayload,
            RequestOptions options
    ) throws CheqiSDKException {
        return issueCreditNote(identificationDetails, parentCheqiReceiptId, creditNotePayload, null, options);
    }

    public CreditNoteResult issueCreditNote(
            IdentificationDetails identificationDetails,
            String parentCheqiReceiptId,
            Object creditNotePayload,
            UUID storeId
    ) throws CheqiSDKException {
        return issueCreditNote(identificationDetails, parentCheqiReceiptId, creditNotePayload, storeId,
                RequestOptions.defaults());
    }

    public CreditNoteResult issueCreditNote(
            IdentificationDetails identificationDetails,
            String parentCheqiReceiptId,
            Object creditNotePayload
    ) throws CheqiSDKException {
        return issueCreditNote(identificationDetails, parentCheqiReceiptId, creditNotePayload, null,
                RequestOptions.defaults());
    }

    /** Prepare a normal encrypted receipt link. Invoice matching happens only in the receiving wallet. */
    public com.cheqi.sdk.receipt.PreparedReceiptDownload prepareDownload(Object payload, String baseUrl) throws CheqiSDKException {
        requireNonNull(payload, "creditNotePayload");
        try {
            var node = payload instanceof String ? objectMapper.readTree((String) payload) : objectMapper.valueToTree(payload);
            var body = node.path("creditNoteTemplateRequest").isMissingNode() ? node : node.get("creditNoteTemplateRequest");
            if (!body.isObject() || !body.path("documentNumber").isTextual() || !body.path("originatorDocumentReference").isTextual())
                throw validationError("documentNumber and originatorDocumentReference are required");
            requireText(body.path("documentNumber").asText(), "documentNumber");
            requireText(body.path("originatorDocumentReference").asText(), "originatorDocumentReference");
            if (!node.path("taxesApplied").isBoolean()) throw validationError("taxesApplied must be a boolean");
            var document = ((com.fasterxml.jackson.databind.node.ObjectNode) body).deepCopy()
                    .put("taxesApplied", node.path("taxesApplied").asBoolean());
            var downloads = new com.cheqi.sdk.download.DownloadService();
            var link = downloads.generateDownloadLink(baseUrl);
            var envelope = new com.cheqi.sdk.models.generated.ReceiptEnvelope().envelopeVersion(2)
                    .cheqiReceiptId(link.getDownloadId()).receiptUuid(UUID.randomUUID()).receiptGeneratorVersion("credit-note-payload-v1")
                    .putDocumentsItem("CREDIT_NOTE_PAYLOAD", new com.cheqi.sdk.models.generated.ReceiptEnvelopeDocument()
                            .mediaType(com.cheqi.sdk.models.generated.ReceiptEnvelopeDocument.MediaTypeEnum.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(document)));
            return new com.cheqi.sdk.receipt.PreparedReceiptDownload(link.getUrl(), link.getDownloadId(),
                    downloads.encryptDownloadEnvelope(envelope, link.getContentKey()), null);
        } catch (CheqiSDKException e) { throw e; }
        catch (Exception e) { throw new CheqiSDKException("Credit-note download preparation failed", e); }
    }

    public com.cheqi.sdk.receipt.PreparedReceiptDownload prepareDownload(Object payload) throws CheqiSDKException {
        return prepareDownload(payload, "https://receipt.cheqi.io");
    }

    private static void validateDeviceRoute(RecipientResolutionResponse resolution)
            throws CheqiSDKException {
        if (resolution == null || !Boolean.TRUE.equals(resolution.getRouteFound())) {
            throw new CheqiSDKException(
                    "No Cheqi owner-device route was found",
                    CheqiSDKException.ErrorCodes.CUSTOMER_NOT_FOUND,
                    404,
                    null
            );
        }
        requireText(resolution.getMatchId(), "matchId");
        if (resolution.getRecipients() == null || resolution.getRecipients().isEmpty()) {
            throw validationError("Recipient resolution did not include owner devices");
        }
    }

    private static void requireNonNull(Object value, String name) throws CheqiSDKException {
        if (value == null) {
            throw validationError(name + " cannot be null");
        }
    }

    private static void requireText(String value, String name) throws CheqiSDKException {
        if (value == null || value.trim().isEmpty()) {
            throw validationError(name + " cannot be null or empty");
        }
    }

    private static CheqiSDKException validationError(String message) {
        return new CheqiSDKException(
                message,
                CheqiSDKException.ErrorCodes.VALIDATION_ERROR,
                400,
                null
        );
    }
}
