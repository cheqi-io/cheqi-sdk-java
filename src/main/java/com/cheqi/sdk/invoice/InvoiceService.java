package com.cheqi.sdk.invoice;

import com.cheqi.sdk.http.CheqiApiClient;
import com.cheqi.sdk.http.RequestOptions;
import com.cheqi.sdk.http.exceptions.CheqiApiException;
import com.cheqi.sdk.models.generated.ConfirmInvoicePaymentRequest;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Tells buyers when their invoice was paid.
 *
 * <p>Issue the invoice itself with {@code ReceiptService.issueReceipt}, using the buyer's
 * {@code invoiceGrantId} and an amount due above zero.</p>
 */
public class InvoiceService {
    private final CheqiApiClient apiClient;

    public InvoiceService(CheqiApiClient apiClient) {
        this.apiClient = Objects.requireNonNull(apiClient, "apiClient cannot be null");
    }

    public void confirmPayment(String cheqiReceiptId, LocalDate paidAt) throws CheqiApiException {
        confirmPayment(cheqiReceiptId, paidAt, RequestOptions.defaults());
    }

    /**
     * Confirms that you received the full payment. The buyer sees the invoice as paid. Safe to repeat.
     *
     * @param cheqiReceiptId the ID returned when the invoice was issued
     * @param paidAt         the date you received the payment
     * @param options        per-call options, such as the OAuth access token of the connected company
     */
    public void confirmPayment(String cheqiReceiptId, LocalDate paidAt, RequestOptions options)
            throws CheqiApiException {
        apiClient.confirmInvoicePayment(cheqiReceiptId, new ConfirmInvoicePaymentRequest().paidAt(paidAt), options);
    }

    public void withdrawPayment(String cheqiReceiptId) throws CheqiApiException {
        withdrawPayment(cheqiReceiptId, RequestOptions.defaults());
    }

    /** Withdraws a confirmation after a reversal or a mistake. Safe to repeat. */
    public void withdrawPayment(String cheqiReceiptId, RequestOptions options) throws CheqiApiException {
        apiClient.withdrawInvoicePayment(cheqiReceiptId, options);
    }
}
