package com.sobolarent.verification.web;

import com.sobolarent.verification.application.RevealedIdNumbers;
import io.swagger.v3.oas.annotations.media.Schema;

/** The full numbers of one submission. Never cache or log this answer. */
record IdNumbersResponse(
        @Schema(example = "CM95012345ABCD") String nin,
        @Schema(example = "012345678") String cardNumber) {

    static IdNumbersResponse of(RevealedIdNumbers numbers) {
        return new IdNumbersResponse(numbers.nin(), numbers.cardNumber());
    }

    @Override
    public String toString() {
        return "IdNumbersResponse[nin=***, cardNumber=***]";
    }
}
