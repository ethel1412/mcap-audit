package nic.meg.mcap.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ManualAllotmentProgrammeDTO {
    private Integer programmeOfferedId;
    private String programmeName;
    private String shift;
    private Integer totalSeats;
    // ACCEPTED only, per this feature's specific occupied-seat rule — see
    // SeatAllotmentRepository.countAcceptedOnlyByProgrammeOfferedIds for why
    // this intentionally differs from the ACCEPTED+SLIDE_UP rule used
    // elsewhere in the system.
    private Integer occupiedSeats;
    private Integer remainingSeats;
    private boolean canAllot;
}