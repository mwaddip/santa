package santa

// Authored wire vectors for the context-extension downcast probe: a transaction extension value framed by Downcast
// (0x7d) or Upcast (0x7e), at tree v2 and tree v3.
//
// 1. Parse. An extension value is read with getValue and cast to EvaluatedValue (`ContextExtension.scala:61-62`).
//    EvaluatedValue is sealed (`values.scala:310`): Constant, GroupGenerator, Tuple, ConcreteCollection. Upcast and
//    Downcast are Transformers (`trees.scala:396`, `:429`), so the cast fails at the root at every tree version. A
//    Tuple's or a collection's items are read without that cast, so a framing one level down parses.
// 2. Write back. putValue re-enters ValueSerializer.serialize (`SigmaByteWriter.scala:188`), and serialize writes the
//    stripped value only when the strip yields a Constant; otherwise the opcode and the node come from the original
//    value (`ValueSerializer.scala:157-169`, `:362-390`). An Upcast of a Constant is therefore dropped at every depth
//    below tree v3 — inside a Downcast framing, inside a Tuple and inside a collection — while an Upcast whose operand
//    is not a Constant is written verbatim at every tree version.
//
// Every value is built as an AST node and serialized under an explicit VersionContext, never typed as hex. extract()
// re-derives each verdict and each re-serialization through WireCanonicalize and fails loud on a wrong-reason reject
// or a different re-serialization; the hex quoted in each description is what the JVM produced.

import io.circe.Json

import sigma.VersionContext
import sigma.ast.{ConcreteCollection, Downcast, IntConstant, SBigInt, SLong, Tuple, Upcast, SType}
// `Value` is also this trait's box-value bytes, so the AST node is bound under another name.
import sigma.ast.{Value => AValue}
import sigma.serialization.{SigmaSerializer, ValueSerializer}

import RentFixtures._

object AuthoredWireEvaluatedValuesDowncast extends BoxTreeWireFixtures {
  val Source = "santa:authored-downcast-values"
  val OpExt  = "Transaction.extension_downcast_values"

  /** The one-input transaction: 01 | box id (32) | proof 00 | extension 00 | data inputs 00 | tokens 00 | outputs 01. */
  private lazy val plainTx = txWith(placeholderBytes)
  /** The plain transaction with input 0's extension = {0: `value`}. */
  private def extTx(value: String): Array[Byte] = {
    require(hex(plainTx.slice(33, 35)) == "0000", s"unexpected transaction layout ${hex(plainTx)}")
    plainTx.take(34) ++ b("01" + "00" + value) ++ plainTx.drop(35)
  }

  /** `v` as the JVM's value serializer writes it under the version context (`a`, `t`). */
  private def valueHex(v: AValue[_ <: SType], a: Byte, t: Byte): String = VersionContext.withVersions(a, t) {
    val w = SigmaSerializer.startWriter()
    ValueSerializer.serialize(v, w)
    hex(w.toBytes)
  }

  /** The transaction carrying the extension value `v`, required to serialize to the `want` bytes quoted in its name. */
  private def extOf(v: AValue[_ <: SType], want: String, a: Byte, t: Byte): Array[Byte] = {
    val got = valueHex(v, a, t)
    require(got == want, s"the JVM must write $want for this value under ($a, $t), got $got")
    extTx(got)
  }

  /** A non-identity accept under the version (`a`, `t`) instead of (3, 3). */
  private def acceptRewrittenAt(name: String, kind: String, description: String, bytes: Array[Byte],
                                rewritten: Array[Byte], a: Byte, t: Byte): Json = {
    val (in, want) = (hex(bytes), hex(rewritten))
    require(want != in, s"$name: a non-identity accept must change the bytes")
    val out = WireCanonicalize.canonicalize(kind, in, a, t)
    require(out == want, s"$name: the JVM must re-serialize to ${want.take(80)}…, got ${out.take(80)}…")
    entry(name, kind, description, in, "expected_bytes_hex" -> Json.fromString(want))
      .mapObject(_.add("version", Json.obj("activated" -> Json.fromInt(a.toInt), "ergoTree" -> Json.fromInt(t.toInt))))
  }

  /** An identity accept under the version (`a`, `t`). */
  private def acceptAt(name: String, kind: String, description: String, bytes: Array[Byte], a: Byte, t: Byte): Json = {
    val in = hex(bytes)
    val out = WireCanonicalize.canonicalize(kind, in, a, t)
    require(out == in, s"$name: the JVM must round-trip to itself under ($a, $t), got ${out.take(80)}…")
    entry(name, kind, description, in)
      .mapObject(_.add("version", Json.obj("activated" -> Json.fromInt(a.toInt), "ergoTree" -> Json.fromInt(t.toInt))))
  }

  /** A reject under the version (`a`, `t`): the JVM must throw, with every `mention` in the cause chain. */
  private def rejectAt(name: String, kind: String, description: String, bytes: Array[Byte], mention: Seq[String],
                       a: Byte, t: Byte): Json = {
    val in = hex(bytes)
    scala.util.Try(WireCanonicalize.canonicalize(kind, in, a, t)) match {
      case scala.util.Success(out) => sys.error(s"$name: the JVM must REJECT under ($a, $t), got ${out.take(80)}…")
      case scala.util.Failure(e) =>
        val chain = causes(e)
        mention.foreach(m => require(chain.exists(_.contains(m)), s"$name: want '$m' in ${chain.mkString(" <- ")}"))
    }
    entry(name, kind, description, in, "error" -> Json.fromString("errored"))
      .mapObject(_.add("version", Json.obj("activated" -> Json.fromInt(a.toInt), "ergoTree" -> Json.fromInt(t.toInt))))
  }

  private val Cast = "ClassCastException"
  private val RootCast = "the extension's value is cast to EvaluatedValue (ContextExtension.scala:61) and a " +
    "Transformer is not one (values.scala:310): ClassCastException."
  private val ItemsNotCast = "A Tuple's and a collection's items are read without that cast, so the root parses"

  // The six values, as AST nodes. Int(1) is the operand everywhere: it is the only operand whose Upcast is stripped
  // below tree v3, which is what separates D2 and D4 from D5.
  private lazy val DowncastConst = Downcast(IntConstant(1), SLong)
  private lazy val DowncastUpcast = Downcast(Upcast(IntConstant(1), SLong), SBigInt)
  private lazy val UpcastDowncast = Upcast(Downcast(IntConstant(1), SLong), SBigInt)
  private lazy val TupleDowncastUpcast = Tuple(Vector[AValue[SType]](IntConstant(1), DowncastUpcast))
  private lazy val TupleUpcastDowncast = Tuple(Vector[AValue[SType]](IntConstant(1), UpcastDowncast))
  private lazy val CollOfUpcast = ConcreteCollection(Vector(Upcast(IntConstant(1), SLong)), SLong)

  def extract(): Map[String, Json] = {
    val kind = "Transaction"
    val ext = "A one-input transaction whose input 0 carries the extension {0: v}, with v"
    Map(OpExt -> envelope(OpExt, Seq(
      rejectAt("ext-d1-downcast-root-const-reject#0", kind,
        s"$ext = 7d 04 02 05, Downcast(Int(1), Long): the root is a Transformer, so $RootCast The strip decides how " +
        "a value is written, never what parses, so the same bytes reject under (2, 2) as well (the v5 twin).",
        extOf(DowncastConst, "7d040205", 3, 3), Seq(Cast), 3, 3),
      rejectAt("ext-d2-downcast-over-upcast-reject#1", kind,
        s"$ext = 7d 7e 04 02 05 06, Downcast(Upcast(Int(1), Long), BigInt): the root is a Downcast, so $RootCast " +
        "Whether the below-v3 Upcast strip reaches inside the framing cannot be seen at the root — a reject has no " +
        "re-serialization. D4 answers it one level down.",
        extOf(DowncastUpcast, "7d7e04020506", 3, 3), Seq(Cast), 3, 3),
      rejectAt("ext-d3-upcast-over-downcast-reject#2", kind,
        s"$ext = 7e 7d 04 02 05 06, Upcast(Downcast(Int(1), Long), BigInt): the root is an Upcast, so $RootCast " +
        "Below tree v3 this value is written as itself: the strip yields a Downcast, which is not a Constant, so the " +
        "original node is written (ValueSerializer.scala:372-373).",
        extOf(UpcastDowncast, "7e7d04020506", 3, 3), Seq(Cast), 3, 3),
      acceptAt("ext-d4-tuple-downcast-upcast-accept#3", kind,
        s"$ext = 86 02 04 02 7d 7e 04 02 05 06, Tuple(1, Downcast(Upcast(Int(1), Long), BigInt)). $ItemsNotCast, and " +
        "CheckV6Type walks a Tuple's item types (ValidationRules.scala:190): both are BigInt and Int, so rule 1019 " +
        "passes. Round-trip identity at tree v3: nothing is stripped from tree v3.",
        extOf(TupleDowncastUpcast, "860204027d7e04020506", 3, 3), 3, 3),
      acceptAt("ext-d5-tuple-upcast-downcast-accept#4", kind,
        s"$ext = 86 02 04 02 7e 7d 04 02 05 06, Tuple(1, Upcast(Downcast(Int(1), Long), BigInt)). $ItemsNotCast. " +
        "Round-trip identity: the item's operand is a Downcast, not a Constant, so no strip applies at any tree " +
        "version — the v5 twin keeps it.",
        extOf(TupleUpcastDowncast, "860204027e7d04020506", 3, 3), 3, 3),
      acceptAt("ext-d6-coll-of-upcast-accept#5", kind,
        s"$ext = 83 01 05 7e 04 02 05, a ConcreteCollection Coll[Long] whose one item is Upcast(Int(1), Long). The " +
        "item's type matches the declared element type, so ConcreteCollectionSerializer's assert passes. " +
        s"$ItemsNotCast. Round-trip identity at tree v3.",
        extOf(CollOfUpcast, "8301057e040205", 3, 3), 3, 3))))
  }

  /** The v5 file (vectors/wire/v5/authored): the same six values under (2, 2), a pre-6.0 parse context. */
  def extractV5(): Map[String, Json] = {
    val kind = "Transaction"
    val ext = "A one-input transaction whose input 0 carries the extension {0: v}, with v"
    val belowV3 = "Under (2, 2): below tree v3 the serializer drops an Upcast only when the stripped value is a " +
      "Constant (ValueSerializer.scala:157-169, :362-390)."
    Map(OpExt -> envelope(OpExt, Seq(
      rejectAt("ext-d1-downcast-root-const-below-v3-reject#0", kind,
        s"$ext = 7d 04 02 05, Downcast(Int(1), Long): $RootCast The bytes a v4+ block carries are the same at both " +
        "tree versions, and parsing never strips, so a pre-6.0 node rejects it too.",
        extOf(DowncastConst, "7d040205", 2, 2), Seq(Cast), 2, 2),
      rejectAt("ext-d2-downcast-over-upcast-below-v3-reject#1", kind,
        s"$ext = 7d 7e 04 02 05 06, the v6 file's D2, Downcast(Upcast(Int(1), Long), BigInt), under (2, 2): the root " +
        s"is a Downcast, so $RootCast Parsing is version-independent, so this rejects exactly where tree v3 rejects.",
        extOf(DowncastUpcast, "7d7e04020506", 3, 3), Seq(Cast), 2, 2),
      rejectAt("ext-d3-upcast-over-downcast-below-v3-reject#2", kind,
        s"$ext = 7e 7d 04 02 05 06, the v6 file's D3, Upcast(Downcast(Int(1), Long), BigInt), under (2, 2): $RootCast " +
        s"$belowV3 The strip yields a Downcast here, which is not a Constant, so even a re-serialization would keep " +
        "the framing — the v6 file's identity twin.",
        extOf(UpcastDowncast, "7e7d04020506", 3, 3), Seq(Cast), 2, 2),
      acceptRewrittenAt("ext-d4-tuple-downcast-upcast-below-v3-accept#3", kind,
        s"$ext = 86 02 04 02 7d 7e 04 02 05 06, Tuple(1, Downcast(Upcast(Int(1), Long), BigInt)), the v6 file's D4, " +
        s"under (2, 2). $belowV3 putValue re-enters serialize for each item (SigmaByteWriter.scala:188), so the strip " +
        "reaches inside the Downcast framing: the item's Upcast of the Constant 1 is written as the Constant, while " +
        "the framing 7d and the target type 06 stay. NON-IDENTITY, and the tx id hashes the written form.",
        extOf(TupleDowncastUpcast, "860204027d7e04020506", 3, 3),
        extOf(TupleDowncastUpcast, "860204027d040206", 2, 2), 2, 2),
      acceptAt("ext-d5-tuple-upcast-downcast-below-v3-accept#4", kind,
        s"$ext = 86 02 04 02 7e 7d 04 02 05 06, Tuple(1, Upcast(Downcast(Int(1), Long), BigInt)), the v6 file's D5, " +
        s"under (2, 2). $belowV3 The item's operand is a Downcast, not a Constant, so the strip does not apply and " +
        "the original node is written (ValueSerializer.scala:372-373). Round-trip identity, as at tree v3.",
        extOf(TupleUpcastDowncast, "860204027e7d04020506", 3, 3), 2, 2),
      acceptRewrittenAt("ext-d6-coll-of-upcast-below-v3-accept#5", kind,
        s"$ext = 83 01 05 7e 04 02 05, a Coll[Long] whose item is Upcast(Int(1), Long), the v6 file's D6, under " +
        s"(2, 2). $belowV3 The collection serializer writes each item with putValue, so the strip reaches into the " +
        "item too: the element type 05 and the count stay, and the item's Upcast of the Constant 1 becomes 04 02. " +
        "NON-IDENTITY. This is the only reachable form of the requested \"Downcast over a collection of Upcasts\": " +
        "Downcast's operand is bound to SNumericType, so a collection cannot be one.",
        extOf(CollOfUpcast, "8301057e040205", 3, 3),
        extOf(CollOfUpcast, "8301050402", 2, 2), 2, 2))))
  }

  def writeVectors(outDir: java.nio.file.Path): Unit =
    SpecExtract.writeStaging("AuthoredWireEvaluatedValuesDowncast", extract(), outDir)
  def writeVectorsV5(outDir: java.nio.file.Path): Unit =
    SpecExtract.writeStaging("AuthoredWireEvaluatedValuesDowncastV5", extractV5(), outDir)
}