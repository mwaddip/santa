package santa

// Authored eval vectors for numeric v6 owner-type specialization (methods.scala:232-249,
// SigmaBuilder.scala:686-693,757-763).
//
// In sigma-state 6.0.7, SNumericTypeMethods defines bitwise/shift methods with concrete owner
// signatures (e.g. SIntMethods.bitwiseOr: (SInt, SInt) => SInt, SIntMethods.shiftLeft: (SInt, SInt) => SInt).
// When arguments have mismatched widths (e.g. Int.bitwiseOr(Int, Long) or Int.bitwiseOr(Long, Long)):
//   - At parse time, unification fails and MethodCall retains the owner's concrete return type (SInt),
//     so an untaken branch comparing the call with Int parses and evaluates to true, while comparing
//     with Long fails EQ's SameType2 constraint at parse time.
//   - At eval time, evaluating the mismatched call directly throws ClassCastException because
//     userDefinedInvoke casts the receiver and operand to the owner's boxed primitive class.

import io.circe.Json
import scorex.util.encode.Base16
import sigma.VersionContext
import sigma.serialization.SigmaSerializer

object AuthoredEvalNumericOwnerTypeSpecialization {
  val Op     = "MethodCall.int_owner_type_specialization"
  val Source = "santa:authored-numeric-owner-type-specialization"
  val Stamp  = "jvm:sigma-state-6.0.7"
  private val V3: Byte = VersionContext.V6SoftForkVersion

  private val dummyInput: Json =
    Json.obj("kind" -> Json.fromString("Int"), "value" -> Json.fromInt(0))

  private def hx(bs: Array[Byte]): String = Base16.encode(bs).toLowerCase
  private def vlq(n: Int): String = {
    val w = SigmaSerializer.startWriter()
    w.putUInt(n.toLong)
    hx(w.toBytes)
  }
  private def causes(t: Throwable): List[String] =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null)
      .map(c => s"${c.getClass.getSimpleName}(${c.getMessage})").toList
  private def v3Tree(bodyHex: String): String = "0b" + vlq(bodyHex.length / 2) + bodyHex
  private def mc1(tid: Int, mid: Int, obj: String, arg: String): String =
    f"dc${tid}%02x${mid}%02x${obj}01${arg}"
  private def deadEq(lhs: String, rhs: String): String =
    v3Tree("950101010193" + lhs + rhs)

  private val byte1  = "0201"
  private val short1 = "0302"
  private val int1   = "0402"
  private val long1  = "0502"

  private val SameTypeCause  = "ConstraintFailed(Failed constraint sigma.ast.Constraints$SameType2$"
  private val ClassCastCause = "ClassCastException("

  final case class Row(
    id: String,
    slug: String,
    treeHex: String,
    accepts: Boolean,
    what: String,
    cause: String = ""
  )

  val Rows: Seq[Row] = Seq(
    // Five dead-branch EQ cases from Int numeric owner-type specialization:
    Row("A1", "dead_int_bitwiseOr_int_long_eq_int", deadEq(mc1(4, 9, int1, long1), int1), accepts = true,
      "if (true) true else (Int.bitwiseOr(1, 1L) == 1): SIntMethods.bitwiseOr keeps concrete SInt range " +
      "when arg width mismatches, so EQ(SInt, SInt) parses and returns true @20. SEPARATING."),
    Row("A2", "dead_int_shiftLeft_int_long_eq_int", deadEq(mc1(4, 12, int1, long1), int1), accepts = true,
      "if (true) true else (Int.shiftLeft(1, 1L) == 1): SIntMethods.shiftLeft keeps concrete SInt range, " +
      "so EQ(SInt, SInt) parses and returns true @20. SEPARATING."),
    Row("A3", "dead_int_bitwiseOr_long_long_eq_int", deadEq(mc1(4, 9, long1, long1), int1), accepts = true,
      "if (true) true else (Int.bitwiseOr(1L, 1L) == 1): even when both receiver and arg are Long, " +
      "SIntMethods.bitwiseOr keeps concrete owner type SInt, so EQ(SInt, SInt) parses and returns true @20. SEPARATING."),
    Row("A4", "dead_int_bitwiseOr_int_long_eq_long", deadEq(mc1(4, 9, int1, long1), long1), accepts = false,
      "if (true) true else (Int.bitwiseOr(1, 1L) == 1L): SIntMethods.bitwiseOr has static type SInt, so " +
      "EQ(SInt, SLong) fails SameType2 constraint at parse time even in an untaken branch. SEPARATING.",
      cause = SameTypeCause),
    Row("A5", "dead_int_bitwiseOr_long_long_eq_long", deadEq(mc1(4, 9, long1, long1), long1), accepts = false,
      "if (true) true else (Int.bitwiseOr(1L, 1L) == 1L): SIntMethods.bitwiseOr has static type SInt " +
      "(owner type, not receiver type), so EQ(SInt, SLong) rejects at parse time. SEPARATING.",
      cause = SameTypeCause),

    // Live eval cases and valid controls for Int:
    Row("B1", "live_int_bitwiseOr_int_long", v3Tree(mc1(4, 9, int1, long1)), accepts = false,
      "Int.bitwiseOr(1, 1L) evaluated live: throws ClassCastException (Long cannot be cast to Integer). SEPARATING.",
      cause = ClassCastCause),
    Row("B2", "live_int_shiftLeft_int_long", v3Tree(mc1(4, 12, int1, long1)), accepts = false,
      "Int.shiftLeft(1, 1L) evaluated live: throws ClassCastException (Long cannot be cast to Integer). SEPARATING.",
      cause = ClassCastCause),
    Row("B3", "live_int_bitwiseOr_long_long", v3Tree(mc1(4, 9, long1, long1)), accepts = false,
      "Int.bitwiseOr(1L, 1L) evaluated live: throws ClassCastException on Long receiver. SEPARATING.",
      cause = ClassCastCause),
    Row("B4", "live_int_bitwiseOr_int_int_control", v3Tree(mc1(4, 9, int1, int1)), accepts = true,
      "Int.bitwiseOr(1, 1) evaluated live: returns Int(1) @19. CONTROL."),
    Row("B5", "live_int_shiftLeft_int_int_control", v3Tree(mc1(4, 12, int1, int1)), accepts = true,
      "Int.shiftLeft(1, 1) evaluated live: returns Int(2) @19. CONTROL."),

    // Companion Byte / Short / Long owner-type specialization accept/reject pairs:
    Row("C1", "dead_byte_bitwiseOr_byte_int_eq_byte", deadEq(mc1(2, 9, byte1, int1), byte1), accepts = true,
      "if (true) true else (Byte.bitwiseOr(1.toByte, 1) == 1.toByte): SByte owner type parses. SEPARATING."),
    Row("C2", "dead_byte_bitwiseOr_byte_int_eq_int", deadEq(mc1(2, 9, byte1, int1), int1), accepts = false,
      "if (true) true else (Byte.bitwiseOr(1.toByte, 1) == 1): EQ(SByte, SInt) rejects at parse. SEPARATING.",
      cause = SameTypeCause),
    Row("C3", "dead_short_bitwiseOr_short_int_eq_short", deadEq(mc1(3, 9, short1, int1), short1), accepts = true,
      "if (true) true else (Short.bitwiseOr(1.toShort, 1) == 1.toShort): SShort owner type parses. SEPARATING."),
    Row("C4", "dead_short_bitwiseOr_short_int_eq_int", deadEq(mc1(3, 9, short1, int1), int1), accepts = false,
      "if (true) true else (Short.bitwiseOr(1.toShort, 1) == 1): EQ(SShort, SInt) rejects at parse. SEPARATING.",
      cause = SameTypeCause),
    Row("C5", "dead_long_bitwiseOr_long_int_eq_long", deadEq(mc1(5, 9, long1, int1), long1), accepts = true,
      "if (true) true else (Long.bitwiseOr(1L, 1) == 1L): SLong owner type parses. SEPARATING."),
    Row("C6", "dead_long_bitwiseOr_long_int_eq_int", deadEq(mc1(5, 9, long1, int1), int1), accepts = false,
      "if (true) true else (Long.bitwiseOr(1L, 1) == 1): EQ(SLong, SInt) rejects at parse. SEPARATING.",
      cause = SameTypeCause)
  )

  def extract(): Map[String, Json] = {
    val entries = Rows.zipWithIndex.map { case (row, i) =>
      val name = s"${row.slug}-${if (row.accepts) "accept" else "errored"}#$i"
      val script = s"[${row.id}] ${row.what}"
      if (row.accepts) {
        SpecExtract.authoredEntry(Op, script, row.treeHex, name, dummyInput, V3)
      } else {
        require(row.cause.nonEmpty, s"$name: refusal row must name its cause")
        EvalCore.evalAppliedOutcome(row.treeHex, dummyInput, V3)._2 match {
          case Right(vc) => sys.error(s"$name: must refuse at evaluation, got $vc")
          case Left(t) =>
            val cs = causes(t)
            require(cs.exists(_.startsWith(row.cause)),
              s"$name: refused for another reason (want ${row.cause}): ${cs.mkString(" <- ")}")
        }
        SpecExtract.authoredRejectEntry(Op, script, row.treeHex, name, dummyInput, V3)
      }
    }
    Map(Op -> SpecExtract.authoredEnvelope(Op, entries, Source)
      .mapObject(_.add("blessed_by", Json.fromString(Stamp))))
  }

  def writeVectors(outDir: java.nio.file.Path): Unit =
    SpecExtract.writeStaging("AuthoredEvalNumericOwnerTypeSpecialization", extract(), outDir)
}
