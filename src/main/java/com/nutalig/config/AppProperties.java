package com.nutalig.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.LocalTime;

@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private final Upload upload = new Upload();
    private final RfqPendingAcceptance rfqPendingAcceptance = new RfqPendingAcceptance();
    private final RfqPendingSupplierQuoted rfqPendingSupplierQuoted = new RfqPendingSupplierQuoted();
    private final RfqAutoAssignment rfqAutoAssignment = new RfqAutoAssignment();
    private final ProductTaxonomy productTaxonomy = new ProductTaxonomy();

    @Getter
    @Setter
    public static class ProductTaxonomy {
        private String activeRevision = "REV10";
    }

    @Getter
    @Setter
    public static class Report {
        private Integer version;
    }
    @Getter
    @Setter
    public static class Upload {
        private String dir;
        private String publicBaseUrl;
    }

    @Getter
    @Setter
    public static class RfqPendingAcceptance {
        private boolean enabled = true;
        private String cron = "0 0 10 * * *";
        private int startOffsetDays = 2;
        private int endOffsetDays = 1;
        private LocalTime startTime = LocalTime.of(17, 0);
        private LocalTime endTime = LocalTime.of(17, 0);
        private LocalTime cutoffTime = LocalTime.of(17, 0);
        private LocalTime nextDayStartTime = LocalTime.of(9, 0);
    }

    @Getter
    @Setter
    public static class RfqPendingSupplierQuoted {
        private boolean enabled = true;
        private String cron = "0 1 10 * * *";
    }

    @Getter
    @Setter
    public static class RfqAutoAssignment {
        private boolean enabled = true;
        private String cron = "0 0 9 * * *";
        private int ageHours = 72;
    }
}
