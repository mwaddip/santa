package santa

// Authored eval vectors for SCollection.flatMap (12:15) and SOption.map (36:7) static-vs-runtime
// body type handling in sigma-state 6.0.7 (methods.scala: SCollectionMethods, SOptionMethods).
//
// SCollection.flatMap:
//   Reads the output element RType from `mc.tpe` (SCollection(elemTpe)) via stypeToRType BEFORE
//   iterating, even on an empty collection. When unification fails (mismatched lambda parameter type,
//   non-collection static receiver via If, or non-collection static lambda body via If), `mc.tpe`
//   stays `Coll[OV]` and stypeToRType(OV) throws at eval time (while dead-branch controls prove
//   parse succeeds). When `mc.tpe` is concrete `Coll[Byte]` via `If(false, Coll[Byte](), Coll[Int]())`,
//   flatMap allocates an `Array[Byte]` builder and returns an empty `Coll[Byte]` (`Global.serialize`
//   returns `Coll(0)`). For a non-empty runtime `Coll[Int](1)` under static `Coll[Byte]`,
//   `FuncValue` `checkType` passes because `SType.isValueOfType` checks only `x.isInstanceOf[Coll[_]]`
//   (SType.scala:198); the failure occurs inside `CollOverArray.flatMap` (CollsOverArrays.scala:71-72)
//   with `ClassCastException` when unboxing the `Int` item into the `Array[Byte]` builder.
//
// SOption.map:
//   Does NOT convert `mc.tpe` to an RType during evaluation. Consequently:
//   - None[Int].map((x: Long) => 1) returns None even though unification failed (mc.tpe = Option[R]),
//     and Global.serialize succeeds with Coll(0) because None does not serialize its element type.
//   - If(false, 1, Some(1)).map((x: Int) => 1) returns Some(1) even though mc.tpe = Option[R],
//     whereas Global.serialize on that result throws because DataSerializer reads mc.args(0).tpe =
//     Option[R] and fails on STypeVar("R") when writing the Some payload.
//   - Some(1).map((x: Long) => 1) and Some(1).map((x: Int) => If(false, 1.toByte, 1)) reject in
//     FuncValue parameter / body checkType.

import io.circe.Json
import scorex.util.encode.Base16
import sigma.VersionContext
import sigma.serialization.SigmaSerializer

object AuthoredEvalFlatMapOptionMapBodyType {
  val Op     = "MethodCall.flatmap_option_map_body_type"
  val Source = "santa:authored-eval-flatmap-option-map-body-type"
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
  private def flatMap(recv: String, fn: String): String = "dc0c0f" + recv + "01" + fn
  private def optMap(recv: String, fn: String): String  = "dc2407" + recv + "01" + fn
  private def serialize(arg: String): String            = "dc6a03dd01" + arg

  private val collIntEmpty  = "1000"
  private val collInt1      = "100102"
  private val collByteEmpty = "0e00"
  private val collByte1     = "0e0101"
  private val noneInt       = "db6a0add04"
  private val someInt1      = "dc6a09dd01040204"

  private val ifFalseIntOrCollIntEmpty           = "9501000402" + collIntEmpty
  private val ifFalseIntOrSomeInt1               = "9501000402" + someInt1
  private val ifFalseCollByteEmptyOrCollIntEmpty = "950100" + collByteEmpty + collIntEmpty
  private val ifFalseCollByte1OrCollInt1         = "950100" + collByte1 + collInt1
  private val ifFalseByte1OrInt1                 = "95010002010402"

  private val fnIntToCollInt1                      = "d9010104" + collInt1
  private val fnLongToCollInt1                     = "d9010105" + collInt1
  private val fnIntToIfIntOrCollIntEmpty           = "d9010104" + ifFalseIntOrCollIntEmpty
  private val fnIntToIfCollByteEmptyOrCollIntEmpty = "d9010104" + ifFalseCollByteEmptyOrCollIntEmpty
  private val fnIntToIfCollByte1OrCollInt1         = "d9010104" + ifFalseCollByte1OrCollInt1
  private val fnIntToInt1                          = "d90101040402"
  private val fnLongToInt1                         = "d90101050402"
  private val fnIntToIfByte1OrInt1                 = "d9010104" + ifFalseByte1OrInt1

  private val StypeOvCause        = "RuntimeException(Don't know how to convert SType OV to RType)"
  private val ClassCastCause      = "ClassCastException("
  private val DataSerRCause       = "SerializerException(Don't know how to serialize (1, R))"
  private val InvalidTypeCause    = "InterpreterException(Invalid type returned by evaluator:"

  final case class Row(
    id: String,
    slug: String,
    treeHex: String,
    accepts: Boolean,
    what: String,
    cause: String = ""
  )

  val Rows: Seq[Row] = Seq(
    // --- SCollection.flatMap (12:15) ---
    Row("F1", "flatmap_empty_coll_param_mismatch",
      v3Tree(flatMap(collIntEmpty, fnLongToCollInt1)), accepts = false,
      "Coll[Int]().flatMap((x: Long) => Coll[Int](1)): unification fails leaving mc.tpe = Coll[OV], " +
      "so stypeToRType(OV) rejects even on an empty collection. SEPARATING: catches evaluators that " +
      "read closure.body type instead of mc.tpe.",
      cause = StypeOvCause),
    Row("F2", "flatmap_if_recv_mismatch_empty",
      v3Tree(flatMap(ifFalseIntOrCollIntEmpty, fnIntToCollInt1)), accepts = false,
      "If(false, 1, Coll[Int]()).flatMap((x: Int) => Coll[Int](1)): receiver static type SInt fails " +
      "unification leaving mc.tpe = Coll[OV] -> stypeToRType(OV) rejects. SEPARATING.",
      cause = StypeOvCause),
    Row("F3", "flatmap_if_body_static_non_coll",
      v3Tree(flatMap(collIntEmpty, fnIntToIfIntOrCollIntEmpty)), accepts = false,
      "Coll[Int]().flatMap((x: Int) => If(false, 1, Coll[Int]())): body static type SInt fails " +
      "unification leaving mc.tpe = Coll[OV] -> stypeToRType(OV) rejects. SEPARATING.",
      cause = StypeOvCause),
    Row("F4", "flatmap_nonempty_if_body_empty_wrong_elem",
      v3Tree(flatMap(collInt1, fnIntToIfCollByteEmptyOrCollIntEmpty)), accepts = true,
      "Coll[Int](1).flatMap((x: Int) => If(false, Coll[Byte](), Coll[Int]())): mc.tpe is Coll[Byte] " +
      "and runtime body returns empty Coll[Int](), which passes checkType and yields Coll[Byte]() @109. SEPARATING."),
    Row("F5", "serialize_flatmap_nonempty_if_body_empty_wrong_elem",
      v3Tree(serialize(flatMap(collInt1, fnIntToIfCollByteEmptyOrCollIntEmpty))), accepts = true,
      "Global.serialize(Coll[Int](1).flatMap((x: Int) => If(false, Coll[Byte](), Coll[Int]()))): " +
      "serializes empty Coll[Byte]() as Coll(0.toByte) @134. SEPARATING."),
    Row("F6", "flatmap_nonempty_if_body_nonempty_wrong_elem",
      v3Tree(flatMap(collInt1, fnIntToIfCollByte1OrCollInt1)), accepts = false,
      "Coll[Int](1).flatMap((x: Int) => If(false, Coll[Byte](1), Coll[Int](1))): FuncValue checkType " +
      "checks only x.isInstanceOf[Coll[_]] (SType.scala:198) and passes; CollOverArray.flatMap " +
      "(CollsOverArrays.scala:71-72) then throws ClassCastException when unboxing Int(1) into the " +
      "Array[Byte] builder allocated from stypeToRType(mc.tpe.elemType) = ByteType. SEPARATING.",
      cause = ClassCastCause),
    Row("F7", "flatmap_empty_coll_param_mismatch_dead_branch",
      v3Tree("950101010193b1" + flatMap(collIntEmpty, fnLongToCollInt1) + "0400"), accepts = true,
      "if (true) true else Coll[Int]().flatMap((x: Long) => Coll[Int](1)).size == 0: parses cleanly " +
      "and returns true. CONTROL: proves F1 refusal is at eval, not parse."),
    Row("F8", "flatmap_valid_control",
      v3Tree(flatMap(collInt1, fnIntToCollInt1)), accepts = true,
      "Coll[Int](1).flatMap((x: Int) => Coll[Int](1)): concrete baseline returning Coll[Int](1). CONTROL."),

    // --- SOption.map (36:7) ---
    Row("O1", "option_map_none_param_mismatch",
      v3Tree(optMap(noneInt, fnLongToInt1)), accepts = true,
      "Global.none[Int].map((x: Long) => 1): unification fails leaving mc.tpe = Option[R], but " +
      "SOption.map does not invoke stypeToRType(mc.tpe), returning None @43. SEPARATING."),
    Row("O2", "serialize_option_map_none_param_mismatch",
      v3Tree(serialize(optMap(noneInt, fnLongToInt1))), accepts = true,
      "Global.serialize(Global.none[Int].map((x: Long) => 1)): DataSerializer writes 0x00 for None " +
      "without inspecting Option[R]'s element type, returning Coll(0.toByte) @63. SEPARATING."),
    Row("O3", "option_map_if_recv_mismatch_some",
      v3Tree(optMap(ifFalseIntOrSomeInt1, fnIntToInt1)), accepts = true,
      "If(false, 1, Some(1)).map((x: Int) => 1): unification fails leaving mc.tpe = Option[R], yet " +
      "SOption.map runs the lambda and returns Some(1) @73. SEPARATING."),
    Row("O4", "serialize_option_map_if_recv_mismatch_some",
      v3Tree(serialize(optMap(ifFalseIntOrSomeInt1, fnIntToInt1))), accepts = false,
      "Global.serialize(If(false, 1, Some(1)).map((x: Int) => 1)): DataSerializer reads mc.args(0).tpe = " +
      "Option[R] and fails on STypeVar(R) when serializing Some(1). SEPARATING: catches evaluators that " +
      "infer Option[Int] from closure.body instead of mc.tpe.",
      cause = DataSerRCause),
    Row("O5", "option_map_some_param_mismatch",
      v3Tree(optMap(someInt1, fnLongToInt1)), accepts = false,
      "Global.some[Int](1).map((x: Long) => 1): FuncValue checkType rejects Int(1) against Long param. SEPARATING.",
      cause = InvalidTypeCause),
    Row("O6", "option_map_some_body_type_mismatch",
      v3Tree(optMap(someInt1, fnIntToIfByte1OrInt1)), accepts = false,
      "Global.some[Int](1).map((x: Int) => If(false, 1.toByte, 1)): FuncValue checkType rejects Int(1) " +
      "against declared SByte body type. SEPARATING.",
      cause = InvalidTypeCause),
    Row("O7", "option_map_some_valid_control",
      v3Tree(optMap(someInt1, fnIntToInt1)), accepts = true,
      "Global.some[Int](1).map((x: Int) => 1): concrete baseline returning Some(1). CONTROL.")
  )

  def extract(): Map[String, Json] = {
    val entries = Rows.zipWithIndex.map { case (row, i) =>
      val name   = s"${row.slug}-${if (row.accepts) "accept" else "errored"}#$i"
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
    SpecExtract.writeStaging("AuthoredEvalFlatMapOptionMapBodyType", extract(), outDir)
}
