package com.smartkey.ical;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record IcalImportFeedRequest(@NotBlank @Size(max = 2000) String url) {
}
