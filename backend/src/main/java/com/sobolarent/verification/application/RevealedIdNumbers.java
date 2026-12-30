package com.sobolarent.verification.application;

/** The full NIN and card number of one submission, for an audited reveal. Never logged. */
public record RevealedIdNumbers(String nin, String cardNumber) {

    @Override
    public String toString() {
        return "RevealedIdNumbers[nin=***, cardNumber=***]";
    }
}
