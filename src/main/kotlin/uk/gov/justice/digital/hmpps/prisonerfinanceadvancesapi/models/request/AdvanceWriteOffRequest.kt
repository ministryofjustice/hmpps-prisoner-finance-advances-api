package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request

import io.swagger.v3.oas.annotations.media.Schema
import uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.PostingType
import java.time.Instant

data class AdvanceWriteOffRequest(
  @field:Schema(description = "Time of the write off")
  val writeOffDateTime: Instant,
  @field:Schema(description = "The user who has written off the advance")
  val writtenOffBy: String,
  @field:Schema(description = "The write off amount for the advance")
  val writtenOffAmount: Long,
  @field:Schema(description = "The posting type of the write off, a credit or a debit, in NOMIS account 4104", example = "CR", required = false)
  val writeOffAccountPostingType: PostingType = PostingType.DR,
)
