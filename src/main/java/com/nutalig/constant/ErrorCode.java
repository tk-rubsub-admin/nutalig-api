package com.nutalig.constant;

/**
 * Error codes returned by the API.
 *
 * <p>The nested enums keep codes grouped by business area while the legacy
 * string constants remain available for existing callers.</p>
 */
public final class ErrorCode {

    private ErrorCode() {
    }

    public static final String DATA_NOT_FOUND = "data_not_found";
    public static final String DATA_DUPLICATE = "data_duplicate";
    public static final String INVALID_REQUEST = "invalid_request";
    public static final String TOKEN_EXPIRED = "token_expired";
    public static final String SESSION_REVOKED = "session_revoked";

    public enum RFQ {
        NOT_FOUND("rfq_not_found"),
        INVALID_STATUS("rfq_invalid_status"),
        CUSTOMER_REQUIRED("rfq_customer_required"),
        SUPPLIER_REQUIRED("rfq_supplier_required");

        private final String code;

        RFQ(String code) {
            this.code = code;
        }

        public String getCode() {
            return code;
        }
    }

    public enum QUOTATION {
        NOT_FOUND("quotation_not_found"),
        INVALID_STATUS("quotation_invalid_status"),
        CUSTOMER_REQUIRED("quotation_customer_required");

        private final String code;

        QUOTATION(String code) {
            this.code = code;
        }

        public String getCode() {
            return code;
        }
    }

    public enum SALES_ORDER {

    }
    public enum TRANSPORT {
        CONFIG_DISABLED("transport_disabled"),
        CONNECTION_FAILED("transport_connection_failed"),
        LOCODE_REQUIRED("transport_locode_required"),
        VEHICLE_LOOKUP_UNSUPPORTED("transport_vehicle_lookup_unsupported"),
        PROVIDER_UNSUPPORTED("transport_provider_unsupported"),
        QUOTE_FAILED("transport_quote_failed");

        private final String code;

        TRANSPORT(String code) {
            this.code = code;
        }

        public String getCode() {
            return code;
        }
    }
}
