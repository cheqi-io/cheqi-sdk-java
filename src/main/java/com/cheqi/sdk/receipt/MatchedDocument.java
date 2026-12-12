package com.cheqi.sdk.receipt;

import com.cheqi.sdk.config.ObjectMapperConfig;
import com.cheqi.sdk.models.generated.ReceiptSupplierParty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Embeds the resolved issuing company in the digital document before recipient encryption. */
public final class MatchedDocument {
    private static final ObjectMapper MAPPER = ObjectMapperConfig.getInstance();

    private MatchedDocument() {}

    public static String withSupplierParty(String json, ReceiptSupplierParty supplier) throws JsonProcessingException {
        if (supplier == null) {
            return json;
        }
        ObjectNode document = MAPPER.readerFor(ObjectNode.class)
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readValue(json);
        document.set("supplierParty", MAPPER.valueToTree(supplier));
        return MAPPER.writeValueAsString(document);
    }
}
