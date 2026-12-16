package uk.gov.justice.digital.hmpps.prisonerfinanceadvancesapi.models.enums

enum class AdvancePaymentType {
  INITIAL_PAYMENT,
  REPAYMENT,
  REVERSAL_PAYMENT,
}

fun AdvancePaymentType.toDescription(): String = when (this) {
  AdvancePaymentType.INITIAL_PAYMENT -> "Advance credit"
  AdvancePaymentType.REPAYMENT -> "Payment"
  AdvancePaymentType.REVERSAL_PAYMENT -> "Reversal payment"
}
