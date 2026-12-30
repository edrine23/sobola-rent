package com.sobolarent.legal.application;

import com.sobolarent.identity.SignUpTerms;
import com.sobolarent.legal.LegalDocumentType;
import com.sobolarent.legal.domain.AcceptanceSource;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Sign-up (identity) records the Terms of Service and Privacy Notice versions the person was shown. */
@Component
class SignUpTermsAcceptance implements SignUpTerms {

    private final Acceptances acceptances;

    SignUpTermsAcceptance(Acceptances acceptances) {
        this.acceptances = acceptances;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordAcceptance(UUID userId, int termsVersion, int privacyVersion) {
        acceptances.acceptCurrent(userId, LegalDocumentType.TERMS_OF_SERVICE, termsVersion, AcceptanceSource.SIGNUP);
        acceptances.acceptCurrent(userId, LegalDocumentType.PRIVACY_NOTICE, privacyVersion, AcceptanceSource.SIGNUP);
    }
}
