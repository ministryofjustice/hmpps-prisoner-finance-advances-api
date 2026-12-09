package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.responses

import java.time.Instant
import java.util.UUID

class AdvancePaymentsAndWriteOffResponse (
    val id: UUID,
    val date: Instant,
    val amount: Long,
    val description: String,
    val createdBy: String,
    val location: String,
  )