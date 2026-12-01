import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdminReplyReq(
        @NotBlank @Size(max = 4000) String text,
        boolean internalNote,
        List<String> attachmentUrls) {}
