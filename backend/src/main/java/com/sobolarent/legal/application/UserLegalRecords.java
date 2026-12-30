package com.sobolarent.legal.application;

import com.sobolarent.legal.domain.AcceptanceRecord;
import com.sobolarent.legal.domain.ConsentRecord;
import java.util.List;

/** Everything recorded for one person, for staff (a dispute, a data request). Newest first. */
public record UserLegalRecords(List<AcceptanceRecord> acceptances, List<ConsentRecord> consents) {}
