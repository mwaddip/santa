package santa

// Authored eval vectors proving that SType.isValueOfType(_, STypeVar) is reachable at runtime on
// sigma-state 6.0.7 (SType.scala:212: `case _ => sys.error(s"Unknown type $tpe")`).
//
// Construction:
//   optMapR = If(false, 1, Global.some[Int](1)).map((x: Int) => 1)
//     Unification of SOption.map fails because the receiver's static type is SInt (not Option[T]),
//     leaving mc.tpe = Option[STypeVar("R")] while runtime evaluation returns Some(1).
//   optGetR = OptionGet(optMapR)
//     Has bare static type STypeVar("R") and runtime value Int(1).
//
// Observable behavior:
//   - Raw OptionGet(optMapR) does NOT call Value.checkType, so it evaluates cleanly to Int(1) @88.
//   - Passing optGetR through any node that calls Value.checkType (BlockValue.eval checking a
//     ValDef rhs at values.scala:1027, BlockValue.result at :1034, the taken branch of If at
//     trees.scala:1360/1364, Tuple item at values.scala:830, FuncValue body at values.scala:1080,
//     or OptionGetOrElse default at transformers.scala:634) invokes SType.isValueOfType(1, STypeVar("R"))
//     and fails with RuntimeException("Unknown type R").
//   - By contrast, If(false, optGetR, 1) checks falseBranch.tpe (SInt, trees.scala:1364) rather
//     than If.tpe (trueBranch.tpe = STypeVar("R")), so it returns Int(1) @20.
//   - Controls replacing optMapR with Global.some[Int](1).map((x: Int) => 1) (static Option[SInt])
//     and If(true, 1, optGetR) (static SInt) all accept.

import io.circe.Json
import scorex.util.encode.Base16
import sigma.VersionContext
import sigma.serialization.SigmaSerializer

object AuthoredEvalTypeCheckSTypeVar {
  val Op     = "TypeCheck.stypevar_unknown_type"
  val Source = "santa:authored-eval-typecheck-stypevar"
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

  // If(false, 1, Global.some[Int](1)).map((x: Int) => 1): static Option[R], runtime Some(1).
  private val optMapR   = "dc24079501000402dc6a09dd0104020401d90101040402"
  // OptionGet(optMapR): static STypeVar("R"), runtime Int(1).
  private val optGetR   = "e4" + optMapR
  // Global.some[Int](1).map((x: Int) => 1): static Option[Int], runtime Some(1).
  private val optMapInt = "dc2407dc6a09dd0104020401d90101040402"
  // OptionGet(optMapInt): static SInt, runtime Int(1).
  private val optGetInt = "e4" + optMapInt
  // Global.none[Int]
  private val noneInt   = "db6a0add04"

  private val UnknownTypeRCause = "RuntimeException(Unknown type R)"

  final case class Row(
    id: String,
    slug: String,
    treeHex: String,
    accepts: Boolean,
    what: String,
    cause: String = ""
  )

  val Rows: Seq[Row] = Seq(
    Row("T1", "raw_option_get_stypevar_R", v3Tree(optGetR), accepts = true,
      "OptionGet(If(false, 1, Some(1)).map((x: Int) => 1)): static type is bare STypeVar(R), runtime " +
      "value is Int(1); OptionGet does not invoke Value.checkType, so it returns Int(1) @88. SEPARATING."),
    Row("T2", "valdef_stypevar_R", v3Tree("d801d601" + optGetR + "0101"), accepts = false,
      "BlockValue(ValDef(1, optGetR), true): BlockValue.eval invokes Value.checkType(vd, 1) (values.scala:1027), " +
      "hitting SType.isValueOfType default branch -> RuntimeException(Unknown type R). SEPARATING: catches " +
      "evaluators that treat STypeVar as wildcard-accept in isValueOfType.",
      cause = UnknownTypeRCause),
    Row("T3", "block_result_stypevar_R", v3Tree("d801d6010402" + optGetR), accepts = false,
      "BlockValue(ValDef(1, 1), optGetR): BlockValue.eval invokes Value.checkType(result, 1) (values.scala:1034) -> " +
      "RuntimeException(Unknown type R). SEPARATING.",
      cause = UnknownTypeRCause),
    Row("T4", "if_true_branch_stypevar_R", v3Tree("950101" + optGetR + "0402"), accepts = false,
      "If(true, optGetR, 1): taking trueBranch invokes Value.checkType(trueBranch, 1) (trees.scala:1360) -> " +
      "RuntimeException(Unknown type R). SEPARATING.",
      cause = UnknownTypeRCause),
    Row("T5", "if_false_branch_when_true_is_stypevar_R", v3Tree("950100" + optGetR + "0402"), accepts = true,
      "If(false, optGetR, 1): although If.tpe is trueBranch.tpe = STypeVar(R), If.eval checks the TAKEN " +
      "branch (Value.checkType(falseBranch, 1), trees.scala:1364), so it accepts Int(1) @20. SEPARATING: " +
      "catches evaluators that check If.tpe instead of the taken branch's static type."),
    Row("C1", "if_true_int_false_stypevar_R_control", v3Tree("9501010402" + optGetR), accepts = true,
      "If(true, 1, optGetR): If.tpe is trueBranch.tpe = SInt, so taking trueBranch passes checkType(1, SInt) " +
      "and returns Int(1). CONTROL."),
    Row("C2", "valdef_int_control", v3Tree("d801d601" + optGetInt + "0101"), accepts = true,
      "BlockValue(ValDef(1, optGetInt), true): concrete Option[Int] control matching T2. CONTROL."),
    Row("C3", "block_result_int_control", v3Tree("d801d6010402" + optGetInt), accepts = true,
      "BlockValue(ValDef(1, 1), optGetInt): concrete Option[Int] control matching T3. CONTROL."),
    Row("C4", "if_true_branch_int_control", v3Tree("950101" + optGetInt + "0402"), accepts = true,
      "If(true, optGetInt, 1): concrete Option[Int] control matching T4. CONTROL."),
    Row("T6", "tuple_item_stypevar_R", v3Tree("8602" + optGetR + "0402"), accepts = false,
      "Tuple(optGetR, 1): Tuple.eval invokes Value.checkType on the first item (values.scala:830) -> " +
      "RuntimeException(Unknown type R). SEPARATING.",
      cause = UnknownTypeRCause),
    Row("T7", "func_body_stypevar_R", v3Tree("dad9010104" + optGetR + "010402"), accepts = false,
      "Apply((x: Int) => optGetR, 1): FuncValue invokes Value.checkType(body, 1) (values.scala:1080) -> " +
      "RuntimeException(Unknown type R). SEPARATING.",
      cause = UnknownTypeRCause),
    Row("T8", "option_get_or_else_default_stypevar_R", v3Tree("e5" + noneInt + optGetR), accepts = false,
      "OptionGetOrElse(Global.none[Int], optGetR): invokes Value.checkType(default, 1) (transformers.scala:634) -> " +
      "RuntimeException(Unknown type R). SEPARATING.",
      cause = UnknownTypeRCause)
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
    SpecExtract.writeStaging("AuthoredEvalTypeCheckSTypeVar", extract(), outDir)
}
