package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.request

import com.fasterxml.jackson.annotation.JsonIgnore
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
  @field:Schema(description = "True if the writeOff request is reversing a write-off transaction, defaults to false", required = false)
  val isReversal: Boolean = false,
) {
  @get:Schema(hidden = true)
  @get:JsonIgnore
  val writeOffAccountPostingType: PostingType get() {
    if (isReversal) {
      return PostingType.CR
    } else {
      return PostingType.DR
    }
  }
}
