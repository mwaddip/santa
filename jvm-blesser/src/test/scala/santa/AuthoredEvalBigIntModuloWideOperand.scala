package santa

// Authored eval vectors for BigInt.Modulo with wide pre-v3 arithmetic operands (tree v0 vs tree v3).
//
// Scope note for wide Modulo RESULTS on arithmetic operands:
//   CBigInt.mod (CBigInt.scala:47) wraps java.math.BigInteger.mod(m), which requires m > 0 and
//   returns 0 <= r < m. For sigma-state arithmetic and serialized BigInt inputs below tree version 3,
//   the largest wide CBigInt reachable without already throwing in add/sub/mul/shiftLeft is
//   X = BigInt.MIN / -1 = 2^255 (CBigInt.scala:18,45). For any positive modulus m <= 2^255,
//   0 <= r <= m - 1 <= 2^255 - 1 = BigInt.MAX, so arithmetic operands cannot produce a Modulo
//   output >= 2^255. (Separately, a pre-v3 script receiving an in-memory node-constructed CHeader
//   with powDistance > 2^255 via ergo-core Header.scala:176 bypasses CBigInt's v3 constructor gate
//   and is outside the closed arithmetic eval tier.)
//
// What IS directly observable in the eval tier is Modulo with a wide dividend or wide modulus
// X = 2^255:
//   - At tree v0, CBigInt's constructor does not range-check X, so X % 7 = 1, (-1) % X = BigInt.MAX
//     (2^255 - 1, the largest Modulo result reachable from sigma-state arithmetic operands), and
//     X % X = 0 all accept.
//   - At tree v3, constructing X itself throws ArithmeticException ("Too big bigint value") before
//     Modulo executes.

import java.math.BigInteger

import io.circe.Json
import scorex.util.encode.Base16
import sigma.VersionContext
import sigma.ast._
import sigma.serialization.{SigmaSerializer, ValueSerializer}

object AuthoredEvalBigIntModuloWideOperand {
  val V3: Byte = VersionContext.V6SoftForkVersion
  val Op       = "BigInt.modulo_wide_operand"
  val Source   = "santa:authored-eval-bigint-modulo-wide-operand"
  val Stamp    = "jvm:sigma-state-6.0.7"

  private val dummyInput: Json =
    Json.obj("kind" -> Json.fromString("Int"), "value" -> Json.fromInt(0))

  private def any(v: Value[_ <: SType]): Value[SType] = v.asInstanceOf[Value[SType]]
  private def as(v: Value[SType]): Value[SBigInt.type] = v.asInstanceOf[Value[SBigInt.type]]
  private def hx(bs: Array[Byte]): String = Base16.encode(bs).toLowerCase
  private def vlq(n: Int): String = {
    val w = SigmaSerializer.startWriter()
    w.putUInt(n.toLong)
    hx(w.toBytes)
  }
  private def causes(t: Throwable): List[String] =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null)
      .map(c => s"${c.getClass.getSimpleName}(${c.getMessage})").toList

  private def body(ast: Value[SType], treeV: Int): String =
    VersionContext.withVersions(V3, treeV.toByte) {
      val w = SigmaSerializer.startWriter()
      ValueSerializer.serialize(ast, w)
      hx(w.toBytes)
    }

  private def tree(bodyHex: String, treeV: Int): String =
    if (treeV == 0) "00" + bodyHex else "0b" + vlq(bodyHex.length / 2) + bodyHex

  private val Two255: BigInteger = BigInteger.ONE.shiftLeft(255)
  private val Min: BigInteger    = Two255.negate()
  private val Max: BigInteger    = Two255.subtract(BigInteger.ONE)

  private def BI(n: BigInteger): Value[SType] = any(BigIntConstant(n))
  private def BI(n: Long): Value[SType]       = BI(BigInteger.valueOf(n))
  private def div(l: Value[SType], r: Value[SType]): Value[SType] =
    any(ArithOp(as(l), as(r), ArithOp.Division.opCode))
  private def mod(l: Value[SType], r: Value[SType]): Value[SType] =
    any(ArithOp(as(l), as(r), ArithOp.Modulo.opCode))

  // X = BigInt.MIN / -1 = 2^255 below tree v3; throws "Too big bigint value" at tree v3.
  private val X: Value[SType] = div(BI(Min), BI(-1L))
  private val WideBigIntCause = "ArithmeticException(Too big bigint value"

  final case class Row(
    id: String,
    slug: String,
    ast: () => Value[SType],
    treeV: Int,
    accepts: Boolean,
    what: String,
    cause: String = ""
  )

  val Rows: Seq[Row] = Seq(
    Row("M1", "wide_dividend_mod_7_v0", () => mod(X, BI(7L)), 0, accepts = true,
      "(BigInt.MIN / -1) % 7 at tree v0: wide dividend 2^255 is accepted below v3 and reduces to 1 " +
      "(2^255 mod 7 = 1). SEPARATING: catches evaluators that reject wide BigInt operands at v0."),
    Row("M1v3", "wide_dividend_mod_7_v3", () => mod(X, BI(7L)), 3, accepts = false,
      "(BigInt.MIN / -1) % 7 at tree v3: throws ArithmeticException (Too big bigint value) when " +
      "constructing 2^255 before Modulo runs. SEPARATING: v3 gate companion to M1.",
      cause = WideBigIntCause),
    Row("M2", "minus_one_mod_wide_modulus_v0", () => mod(BI(-1L), X), 0, accepts = true,
      "BigInt(-1) % (BigInt.MIN / -1) at tree v0: wide modulus 2^255 produces BigInt.MAX (2^255 - 1), " +
      "the largest BigInt.mod result reachable from arithmetic BigInt operands below v3. SEPARATING."),
    Row("M2v3", "minus_one_mod_wide_modulus_v3", () => mod(BI(-1L), X), 3, accepts = false,
      "BigInt(-1) % (BigInt.MIN / -1) at tree v3: throws ArithmeticException when constructing modulus " +
      "2^255. SEPARATING: v3 gate companion to M2.",
      cause = WideBigIntCause),
    Row("M3", "wide_dividend_mod_wide_modulus_v0", () => mod(X, X), 0, accepts = true,
      "(BigInt.MIN / -1) % (BigInt.MIN / -1) at tree v0: both dividend and modulus are 2^255; returns 0. " +
      "SEPARATING."),
    Row("M3v3", "wide_dividend_mod_wide_modulus_v3", () => mod(X, X), 3, accepts = false,
      "(BigInt.MIN / -1) % (BigInt.MIN / -1) at tree v3: throws ArithmeticException at dividend 2^255. " +
      "SEPARATING: v3 gate companion to M3.",
      cause = WideBigIntCause),
    Row("M4", "minus_one_mod_max_v0_control", () => mod(BI(-1L), BI(Max)), 0, accepts = true,
      "BigInt(-1) % BigInt.MAX at tree v0: in-range baseline returning 2^255 - 2. CONTROL."),
    Row("M5", "min_mod_max_v3_control", () => mod(BI(Min), BI(Max)), 3, accepts = true,
      "BigInt.MIN % BigInt.MAX at tree v3: in-range negative edge returning 2^255 - 2. CONTROL.")
  )

  def extract(): Map[String, Json] = {
    val entries = Rows.zipWithIndex.map { case (row, i) =>
      val treeHex = tree(body(row.ast(), row.treeV), row.treeV)
      val name    = s"${row.slug}-${if (row.accepts) "accept" else "errored"}#$i"
      val script  = s"[${row.id}] ${row.what}"
      if (row.accepts) {
        SpecExtract.authoredEntryV(Op, script, treeHex, name, dummyInput, V3, ergoTree = row.treeV)
      } else {
        require(row.cause.nonEmpty, s"$name: refusal row must name its cause")
        EvalCore.evalAppliedOutcome(treeHex, dummyInput, V3)._2 match {
          case Right(vc) => sys.error(s"$name: must refuse at evaluation, got $vc")
          case Left(t) =>
            val cs = causes(t)
            require(cs.exists(_.startsWith(row.cause)),
              s"$name: refused for another reason (want ${row.cause}): ${cs.mkString(" <- ")}")
        }
        SpecExtract.authoredRejectEntryV(Op, script, treeHex, name, dummyInput, V3, ergoTree = row.treeV)
      }
    }
    Map(Op -> SpecExtract.authoredEnvelope(Op, entries, Source)
      .mapObject(_.add("blessed_by", Json.fromString(Stamp))))
  }

  def writeVectors(outDir: java.nio.file.Path): Unit =
    SpecExtract.writeStaging("AuthoredEvalBigIntModuloWideOperand", extract(), outDir)
}
