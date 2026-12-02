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
public class ApplicantPreferenceDTO {
    private Integer preferenceOrder;
    private Integer programmeOfferedId;
    private String programmeName;
    private String instituteName;
    private String shift;
}