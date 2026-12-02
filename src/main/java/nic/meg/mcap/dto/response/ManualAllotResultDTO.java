package nic.meg.mcap.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ManualAllotResultDTO {
    // Echoed back from the request so the client can resend the exact same
    // pair, unchanged, to /pay-offline once the fee has actually been paid.
    // No seat_allotment row exists yet at this point, so there is no
    // allotmentId to hand back.
    private Long applicationId;
    private Integer programmeOfferedId;
    private String programmeName;
    private String instituteName;
    private String shift;
    private BigDecimal acceptanceFee;   // may be null if no fee structure configured
    private String message;
}