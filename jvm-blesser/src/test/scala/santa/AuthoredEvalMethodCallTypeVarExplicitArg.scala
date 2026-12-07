package santa

// Authored eval vectors for explicit type arguments containing a type variable or polymorphic
// function across all six v6 methods that declare explicitTypeArgs (SMethod.scala:108-115,
// MethodCallSerializer.scala:77-94, values.scala:1355-1357, Evaluation.scala:18-56):
//   - SGlobal.none (106:10)
//   - SGlobal.some (106:9)
//   - SGlobal.deserializeTo (106:4)
//   - SGlobal.fromBigEndianBytes (106:5)
//   - SBox.getReg (99:19)
//   - SContext.getVarFromInput (101:12)
//
// MethodCallSerializer.getSpecializedMethodFor applies explicitTypeSubst FIRST, then runs
// specializeFor(obj.tpe, argTypes). SMethod.extraDescriptors runs stypeToRType on the resulting
// specialized method's mtype BEFORE MethodCall.tpe applies explicitTypeSubst a second time,
// whereas SGlobal.deserializeTo_eval reads mc.tpe (post-second-substitution).
//
// For methods whose parameters do not mention T (none, deserializeTo, fromBigEndianBytes, getReg,
// getVarFromInput), an explicit type arg containing an STypeVar (Q, Option[Q], T, Coll[T]) leaves
// that STypeVar in mtype / mc.tpe, so parse succeeds (dead-branch controls return true) and
// evaluation fails in extraDescriptors / stypeToRType.
//
// For SGlobal.some (SFunc((SGlobal, T), Option[T], [T])), specializeFor unifies the substituted
// parameter type against [obj.tpe, args(0).tpe]:
//   - Global.some[Q](1), Global.some[T](1), Global.some[Option[Q]](none[Int]),
//     Global.some[Coll[Q]](Coll[Int]()), and Global.some[Coll[T]](Coll[Int]()) unify cleanly -> ACCEPT.
//   - Global.some[Q](OptionGet(optMapR)) (arg static type STypeVar(R)) and
//     If(false, 1, Global).some[Q](1) (non-Global receiver) fail unification -> REJECT.
//   - Global.some[Int](OptionGet(optMapR)) substitutes T -> SInt concretely -> ACCEPT.
//
// Second-substitution distinction (F4 vs D7):
//   - Global.fromBigEndianBytes[SFunc([Int], Int, [T])](Coll(1.toByte)): specMethod.stype.tRange
//     still has tpeParams = [T], so extraDescriptors fails stypeToRType BEFORE evaluating args.
//   - Global.deserializeTo[SFunc([Int], Int, [T])](Coll(0.toByte)): mc.tpe applies {T -> ...} a
//     second time, stripping T from root SFunc.tpeParams so stypeToRType succeeds and failure
//     moves to DataSerializer rule 1009 ("Data value of the type with the code 112 cannot be deserialized.").

import io.circe.Json
import scorex.util.encode.Base16
import sigma.VersionContext
import sigma.serialization.SigmaSerializer

object AuthoredEvalMethodCallTypeVarExplicitArg {
  val Op     = "MethodCall.type_var_in_explicit_arg"
  val Source = "santa:authored-methodcall-type-var-explicit-arg"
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

  private val qVar        = "670151"             // STypeVar("Q")
  private val tVar        = "670154"             // STypeVar("T")
  private val optQ        = "24670151"           // Option[Q]
  private val collQ       = "0c670151"           // Coll[Q]
  private val collT       = "0c670154"           // Coll[T]
  private val polyFuncInt = "7001040401670154"   // SFunc(args=[Int], result=Int, tpeParams=[T])

  // Box constant from AuthoredMethodCallStaticType (value 1_000_000, P2PK G, empty regs/tokens).
  private val boxConst =
    "63c0843d0008cd0279be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798" +
    "000000000000000000000000000000000000000000000000000000000000000000000000"
  // 1 arg: IntConstant(4) = zigzag 8.
  private val boxGetRegArgs = "010408"

  // OptionGet(If(false, 1, Some(1)).map((x: Int) => 1)): static type STypeVar("R"), runtime Int(1).
  private val optGetR = "e4dc24079501000402dc6a09dd0104020401d90101040402"

  private val StypeToRTypeCause   = "RuntimeException(Don't know how to convert SType "
  private val DataSerNoSFuncCause = "SerializerException(Data value of the type with the code 112 cannot be deserialized.)"

  final case class Row(
    id: String,
    slug: String,
    treeHex: String,
    accepts: Boolean,
    what: String,
    cause: String = ""
  )

  val Rows: Seq[Row] = Seq(
    // --- SGlobal.none (106:10) ---
    Row("N1", "global_none_Q_isDefined", "0b0ad1efe6db6a0add670151", accepts = false,
      "sigmaProp(!Global.none[Q].isDefined): explicit type arg STypeVar(Q) fails in extraDescriptors / " +
      "stypeToRType at eval. SEPARATING.",
      cause = StypeToRTypeCause),
    Row("N2", "global_none_Q", v3Tree("db6a0add" + qVar), accepts = false,
      "Global.none[Q]: bare call fails in extraDescriptors / stypeToRType(Q). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("N3", "global_none_Option_Q", v3Tree("db6a0add" + optQ), accepts = false,
      "Global.none[Option[Q]]: nested type variable Q inside Option[Q] fails in stypeToRType. SEPARATING.",
      cause = StypeToRTypeCause),
    Row("N4", "global_none_T", v3Tree("db6a0add" + tVar), accepts = false,
      "Global.none[T]: self-named type variable T fails in extraDescriptors / stypeToRType(T). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("N5", "global_none_Q_dead_branch", v3Tree("9501010101e6db6a0add" + qVar), accepts = true,
      "if (true) true else Global.none[Q].isDefined: parses cleanly and returns true without calling " +
      "extraDescriptors. CONTROL: proves refusal is at eval, not parse."),
    Row("N6", "global_none_Int_control", v3Tree("db6a0add04"), accepts = true,
      "Global.none[Int]: concrete type argument returns None. CONTROL."),

    // --- SGlobal.some (106:9) ---
    Row("S1", "global_some_Q_int_arg", v3Tree("dc6a09dd010402" + qVar), accepts = true,
      "Global.some[Q](1): MethodCallSerializer applies T -> Q then specializeFor unifies Q := SInt from " +
      "IntConstant(1), so mtype.tRange is Option[SInt] and extraDescriptors succeeds (Some(1) @19). " +
      "SEPARATING: catches evaluators that run stypeToRType on raw explicitTypeArgs[T] instead of specialized mtype."),
    Row("S2", "global_some_T_int_arg", v3Tree("dc6a09dd010402" + tVar), accepts = true,
      "Global.some[T](1): T -> T then specializeFor unifies T := SInt from IntConstant(1) -> ACCEPTS (Some(1) @19). " +
      "SEPARATING."),
    Row("S3", "serialize_global_some_Q_int_arg", v3Tree("dc6a03dd01dc6a09dd010402" + qVar), accepts = true,
      "Global.serialize(Global.some[Q](1)): mc.tpe is Option[SInt], so serialization succeeds with Coll(1, 2) @42. " +
      "SEPARATING."),
    Row("S4", "global_some_Option_Q_none_int", v3Tree("dc6a09dd01db6a0add04" + optQ), accepts = true,
      "Global.some[Option[Q]](Global.none[Int]): specializeFor unifies Option[Q] with Option[SInt] -> Q := SInt, " +
      "so mtype.tRange is Option[Option[SInt]] -> ACCEPTS. SEPARATING."),
    Row("S5", "global_some_Coll_Q_coll_int", v3Tree("dc6a09dd011000" + collQ), accepts = true,
      "Global.some[Coll[Q]](Coll[Int]()): specializeFor unifies Coll[Q] with Coll[SInt] -> Q := SInt -> ACCEPTS. " +
      "SEPARATING."),
    Row("S6", "global_some_Q_unspecialized_arg", v3Tree("dc6a09dd01" + optGetR + qVar), accepts = false,
      "Global.some[Q](OptionGet(optMapR)): arg static type is STypeVar(R), so Q does not unify to a concrete " +
      "type and extraDescriptors rejects (stypeToRType refuses Q). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("S7", "global_some_Int_unspecialized_arg", v3Tree("dc6a09dd01" + optGetR + "04"), accepts = true,
      "Global.some[Int](OptionGet(optMapR)): explicit T -> SInt makes mtype concrete before arg unification -> " +
      "ACCEPTS (Some(1) @102). CONTROL."),
    Row("S8", "global_some_Int_control", v3Tree("dc6a09dd01040204"), accepts = true,
      "Global.some[Int](1): concrete baseline returning Some(1) @19. CONTROL."),

    // --- SGlobal.deserializeTo (106:4) ---
    Row("D1", "global_deserializeTo_Option_Q", "0b0fd1efe6dc6a04dd010e010024670151", accepts = false,
      "sigmaProp(!Global.deserializeTo[Option[Q]](Coll(0.toByte)).isDefined): fails in deserializeTo_eval " +
      "stypeToRType(mc.tpe). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("D2", "global_deserializeTo_Q", v3Tree("dc6a04dd010e0101" + qVar), accepts = false,
      "Global.deserializeTo[Q](Coll(1.toByte)): bare STypeVar(Q) fails in stypeToRType. SEPARATING.",
      cause = StypeToRTypeCause),
    Row("D3", "global_deserializeTo_T", v3Tree("dc6a04dd010e0101" + tVar), accepts = false,
      "Global.deserializeTo[T](Coll(1.toByte)): self-named T leaves mc.tpe = T and fails in stypeToRType. SEPARATING.",
      cause = StypeToRTypeCause),
    Row("D4", "global_deserializeTo_Coll_T", v3Tree("dc6a04dd010e0100" + collT), accepts = false,
      "Global.deserializeTo[Coll[T]](Coll(0.toByte)): double explicit substitution yields Coll[Coll[T]] and " +
      "fails in stypeToRType. SEPARATING.",
      cause = StypeToRTypeCause),
    Row("D5", "global_deserializeTo_Option_Q_dead_branch", v3Tree("9501010101e6dc6a04dd010e0100" + optQ), accepts = true,
      "if (true) true else Global.deserializeTo[Option[Q]](Coll(0.toByte)).isDefined: parses cleanly and " +
      "returns true. CONTROL: proves refusal is at eval, not parse."),
    Row("D6", "global_deserializeTo_Int_control", v3Tree("dc6a04dd010e010204"), accepts = true,
      "Global.deserializeTo[Int](Coll(2.toByte)): concrete baseline returning Int(1). CONTROL."),

    // --- SGlobal.fromBigEndianBytes (106:5) ---
    Row("F1", "global_fromBigEndianBytes_Q", v3Tree("dc6a05dd010e0101" + qVar), accepts = false,
      "Global.fromBigEndianBytes[Q](Coll(1.toByte)): fails in extraDescriptors / stypeToRType(Q). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("F2", "global_fromBigEndianBytes_T", v3Tree("dc6a05dd010e0101" + tVar), accepts = false,
      "Global.fromBigEndianBytes[T](Coll(1.toByte)): self-named T fails in stypeToRType(T). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("F3", "global_fromBigEndianBytes_Byte_control", v3Tree("dc6a05dd010e010102"), accepts = true,
      "Global.fromBigEndianBytes[Byte](Coll(1.toByte)): concrete baseline returning Byte(1). CONTROL."),

    // --- SBox.getReg (99:19) ---
    Row("B1", "box_getReg_Q", v3Tree("dc6313" + boxConst + boxGetRegArgs + qVar), accepts = false,
      "Box.getReg[Q](4): fails in extraDescriptors / stypeToRType(Q). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("B2", "box_getReg_Option_Q", v3Tree("dc6313" + boxConst + boxGetRegArgs + optQ), accepts = false,
      "Box.getReg[Option[Q]](4): nested Q fails in extraDescriptors / stypeToRType. SEPARATING.",
      cause = StypeToRTypeCause),
    Row("B3", "box_getReg_T", v3Tree("dc6313" + boxConst + boxGetRegArgs + tVar), accepts = false,
      "Box.getReg[T](4): self-named T fails in extraDescriptors / stypeToRType(T). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("B4", "box_getReg_Int_control", v3Tree("dc6313" + boxConst + boxGetRegArgs + "04"), accepts = true,
      "Box.getReg[Int](4): concrete baseline returning None. CONTROL."),

    // --- SContext.getVarFromInput (101:12) ---
    Row("C1", "context_getVarFromInput_Q", v3Tree("dc650cfe0203000201" + qVar), accepts = false,
      "CONTEXT.getVarFromInput[Q](0, 1): fails in extraDescriptors / stypeToRType(Q). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("C2", "context_getVarFromInput_Option_Q", v3Tree("dc650cfe0203000201" + optQ), accepts = false,
      "CONTEXT.getVarFromInput[Option[Q]](0, 1): nested Q fails in extraDescriptors / stypeToRType. SEPARATING.",
      cause = StypeToRTypeCause),
    Row("C3", "context_getVarFromInput_T", v3Tree("dc650cfe0203000201" + tVar), accepts = false,
      "CONTEXT.getVarFromInput[T](0, 1): self-named T fails in extraDescriptors / stypeToRType(T). SEPARATING.",
      cause = StypeToRTypeCause),
    Row("C4", "context_getVarFromInput_Int_control", v3Tree("dc650cfe020300020104"), accepts = true,
      "CONTEXT.getVarFromInput[Int](0, 1): concrete baseline returning None. CONTROL."),

    // --- Appended review edge cases (S9, S10, F4, D7) ---
    Row("S9", "global_some_Coll_T_coll_int", v3Tree("dc6a09dd011000" + collT), accepts = true,
      "Global.some[Coll[T]](Coll[Int]()): nested self-named T unifies T := SInt before second explicit " +
      "substitution, so Option[Coll[SInt]] accepts cleanly. SEPARATING."),
    Row("S10", "if_non_global_recv_some_Q", v3Tree("dc6a099501000402dd010402" + qVar), accepts = false,
      "If(false, 1, Global).some[Q](1): receiver static type SInt mismatches SGlobal so specializeFor " +
      "leaves Q unresolved and extraDescriptors rejects. SEPARATING.",
      cause = StypeToRTypeCause),
    Row("F4", "global_fromBigEndianBytes_poly_sfunc_T", v3Tree("dc6a05dd010e0101" + polyFuncInt), accepts = false,
      "Global.fromBigEndianBytes[SFunc([Int], Int, [T])](Coll(1.toByte)): specMethod.stype.tRange keeps " +
      "tpeParams = [T] before second substitution, so extraDescriptors fails stypeToRType before arg eval. " +
      "REGRESSION PIN (coarse errored grading does not separate substitution orders here).",
      cause = StypeToRTypeCause),
    Row("D7", "global_deserializeTo_poly_sfunc_T", v3Tree("dc6a04dd010e0100" + polyFuncInt), accepts = false,
      "Global.deserializeTo[SFunc([Int], Int, [T])](Coll(0.toByte)): mc.tpe applies explicit substitution " +
      "a second time, stripping T from root SFunc.tpeParams so stypeToRType passes and DataSerializer rejects. " +
      "REGRESSION PIN (coarse errored grading does not separate substitution orders here).",
      cause = DataSerNoSFuncCause)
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
    SpecExtract.writeStaging("AuthoredEvalMethodCallTypeVarExplicitArg", extract(), outDir)
}
