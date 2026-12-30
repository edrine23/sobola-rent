package com.sobolarent.legal.web;

import com.sobolarent.legal.application.ConsentChoices;
import io.swagger.v3.oas.annotations.media.Schema;

/** The member's marketing choices. */
record ConsentsResponse(
        @Schema(example = "false", description = "News and offers by email")
        boolean marketingEmail,

        @Schema(example = "false", description = "News and offers by SMS")
        boolean marketingSms) {

    static ConsentsResponse of(ConsentChoices choices) {
        return new ConsentsResponse(choices.marketingEmail(), choices.marketingSms());
    }
}
