package nic.meg.mcap.dto.request;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ManualAllotRequestDTO {
    private Long applicationId;
    private Integer programmeOfferedId;

    // Only used by /pay-offline — a server-side guard against a stray or
    // duplicate click, in addition to whatever client-side double-confirmation
    // the UI already did. Ignored by /allot.
    private Boolean confirmed;
}