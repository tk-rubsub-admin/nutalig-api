package com.nutalig.dto.openai;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class OpenAiUsageSyncRequest {
    private String startDate;
    private String endDate;
}
