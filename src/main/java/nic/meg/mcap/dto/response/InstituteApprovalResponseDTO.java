
package nic.meg.mcap.dto.response;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import nic.meg.mcap.entities.Institute;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class InstituteApprovalResponseDTO {

    private Institute institute;

    private String username;

    // Returned only by the authorized approval operation.
    // Never persist this value.
    private String temporaryPassword;

    private String message;
}
