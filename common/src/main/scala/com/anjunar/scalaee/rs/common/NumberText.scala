package com.anjunar.scalaee.rs.common

/** Large numbers from the text of a parameter or an entity, bounded as the JSON mapper bounds them: a client writes that
  * text, converting n digits costs n² steps, and an exponent stands for zeros that a later rounding or addition writes
  * out, 300 million of them for the eleven characters `1e300000000`.
  */
object NumberText:
  /** The longest text that is read as a number. */
  final val MaxLength = 4096

  /** The most zeros an exponent may stand for. */
  final val MaxZeros = 1000

  private def bounded(text: String): String =
    if text.length > MaxLength then throw new NumberFormatException(s"a number of ${text.length} characters; at most $MaxLength are read")
    text

  def bigInt(text: String): BigInt = BigInt(bounded(text))

  def bigDecimal(text: String): BigDecimal =
    val d     = new java.math.BigDecimal(bounded(text))
    val scale = d.scale.toLong
    if (if scale < 0 then -scale else scale - d.precision) > MaxZeros then
      throw new NumberFormatException(s"an exponent that stands for more than $MaxZeros zeros")
    BigDecimal(text)
