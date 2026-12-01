    public record AdminReplyReq(
            @NotBlank @Size(max = 4000) String text,
            boolean internalNote,
            List<String> attachmentUrls) {}
