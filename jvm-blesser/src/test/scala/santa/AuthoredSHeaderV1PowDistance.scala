package santa

// Authored wire + eval vectors for v1 Autolykos Header powDistance bounds and canonical encoding
// in ErgoHeader.sigmaSerializer (sigma-state 6.0.7, ErgoHeader.scala:61-80; BigIntegers.scala:110-118).
//
// ErgoHeader.sigmaSerializer parses a v1 header's powDistance via:
//   val dBytesLength = r.getUByte()
//   val d = BigIntegers.fromUnsignedByteArray(r.getBytes(dBytesLength)).toSignedBigIntValueExact
//
// Three observable sigma-state behaviors are pinned across Constant (wire), ErgoTree v3 segregated
// SHeader constant (wire), and Global.deserializeTo[Header] (eval):
//   1. Range bound: toSignedBigIntValueExact requires bitLength <= 255 (d < 2^255). d = 2^255 - 1
//      (32 bytes: 0x7f ff..ff) accepts; d = 2^255 (32 bytes: 0x80 00..00) and d = 2^256 (33 bytes:
//      0x01 00..00) reject with ArithmeticException ("BigInteger out of 256 bit range"). In a
//      size-flagged v3 ErgoTree this is not a ValidationException, so it rejects rather than
//      soft-fork degrading.
//   2. Leading-zero canonicalization vs retained _bytes: dLen = 33 with 0x00 7f ff..ff parses as
//      2^255 - 1. Wire re-serialization (ErgoHeader.sigmaSerializer.serialize) strips the leading
//      zero to dLen = 32 (non-identity wire round-trip), whereas eval Global.deserializeTo[Header]
//      returns the CHeader whose ErgoHeader.bytes retains the consumed non-canonical slice
//      (ErgoHeader.scala:132-136,167-180; EvalCore.scala:175-177).
//   3. Zero canonical encoding: sigma.crypto.BigIntegers.asUnsignedByteArray(BigInteger.ZERO) strips
//      the single 0x00 byte and returns an empty array, so sigma-state serializes d = 0 canonically
//      as dLen = 0 (0x00), and wire re-serialization canonicalizes dLen = 1 [0x00] to dLen = 0.
//
// Contrast with ergo-core 6.0.8 node HeaderSerializer (AutolykosSolution.scala:7,69,82-83, pinned
// separately on the NiPoPoW tier in NipopowProve.v1_pow_distance.json):
//   - ergo-core parses d with BigInt(BigIntegers.fromUnsignedByteArray(...)) (no 2^255 parse bound),
//     accepting d = 2^255 and d = 2^256 at parse time.
//   - ergo-core imports org.bouncycastle.util.BigIntegers from bcprov-jdk15to18 1.85.1, whose
//     asUnsignedByteArray(BigInteger.ZERO) preserves the single 0x00 byte and writes dLen = 1 [0x00].

import io.circe.Json
import org.ergoplatform.{AutolykosSolution, ErgoHeader}
import scorex.util.encode.Base16
import sigma.VersionContext
import sigma.serialization.SigmaSerializer

object AuthoredSHeaderV1PowDistance {
  val V3: Byte = VersionContext.V6SoftForkVersion
  val Stamp    = "jvm:sigma-state-6.0.7"
  val Source   = "santa:authored-sheader-v1-pow-distance"

  val OpConstant = "Constant.sheader_v1_pow_distance"
  val OpErgoTree = "ErgoTree.sheader_v1_pow_distance"
  val OpEval     = "Global.deserializeTo_header_v1_pow_distance"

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

  // Mainnet v2 header fixture from AuthoredHeaderProps, converted to a valid v1 header with d = 0.
  private val mainnetV2Hex =
    "02ac2101807f0000ca01ff0119db227f202201007f62000177a080005d440896d05d3f80dcff7f5e7f59007294c180808d0158d1ff6ba10000f901c7f0ef87dcfff17fffacb6ff7f7f1180d2ff7f1e24ffffe1ff937f807f0797b9ff6ebdae007e5c8c00b8403d3701557181c8df800001b6d5009e2201c6ff807d71808c00019780f087adb3fcdbc0b3441480887f80007f4b01cf7f013ff1ffff564a0000b9a54f00770e807f41ff88c00240000080c0250000000003bedaee069ff4829500b3c07c4d5fe6b3ea3d3bf76c5c28c1d4dcdb1bed0ade0c0000000000003105"

  /** Prefix of the serialized v1 header up to (and excluding) the trailing dBytesLength byte. */
  private lazy val v1PrefixBeforeDLen: String = {
    val base = ErgoHeader.sigmaSerializer.parse(
      SigmaSerializer.startReader(Base16.decode(mainnetV2Hex).get))
    val v1Zero = base.copy(
      version = 1.toByte,
      powSolution = new AutolykosSolution(
        base.powSolution.pk, base.powSolution.pk, base.powSolution.n, BigInt(0)),
      votes = Array[Byte](0, 0, 0),
      unparsedBytes = Array.emptyByteArray
    )
    val w = SigmaSerializer.startWriter()
    ErgoHeader.sigmaSerializer.serialize(v1Zero, w)
    val raw = hx(w.toBytes)
    require(raw.endsWith("00"), s"expected v1 d=0 header to end with dLen=0x00, got ${raw.takeRight(8)}")
    raw.dropRight(2)
  }

  private def v1HeaderHex(dBytesHex: String): String =
    v1PrefixBeforeDLen + "%02x".format(dBytesHex.length / 2) + dBytesHex

  final case class Row(
    id: String,
    slug: String,
    dBytesHex: String,
    accepts: Boolean,
    identity: Boolean,
    wireConstWhat: String,
    wireTreeWhat: String,
    evalWhat: String,
    cause: String = ""
  )

  private val ArithOverflowCause = "ArithmeticException(BigInteger out of 256 bit range)"

  val Rows: Seq[Row] = Seq(
    Row("A", "v1_d_zero_len0", "", accepts = true, identity = true,
      wireConstWhat =
        "v1 Header Constant with powDistance = 0 encoded canonically for sigma-state as dLen = 0 (empty d bytes). " +
        "sigma.crypto.BigIntegers.asUnsignedByteArray(ZERO) returns an empty array (BigIntegers.scala:110-118), " +
        "so sigma-state round-trips dLen = 0 byte-identically. SEPARATING: catches sigma-state writers that emit 01 00.",
      wireTreeWhat =
        "v3 ErgoTree segregated SHeader constant with powDistance = 0 encoded as dLen = 0 (empty d bytes). " +
        "sigma.crypto.BigIntegers.asUnsignedByteArray(ZERO) returns an empty array, so structural re-serialization " +
        "round-trips byte-identically. SEPARATING.",
      evalWhat =
        "Global.deserializeTo[Header] on a v1 header with powDistance = 0 (dLen = 0): parses cleanly and retains " +
        "the consumed input slice in ErgoHeader.bytes (ending 0x00). SEPARATING."),
    Row("B", "v1_d_zero_len1_noncanon", "00", accepts = true, identity = false,
      wireConstWhat =
        "v1 Header Constant with powDistance = 0 encoded non-canonically as dLen = 1, [0x00]. " +
        "Accepted at parse and canonicalized to dLen = 0 on re-serialization (non-identity wire round-trip). " +
        "SEPARATING: pins sigma-state canonical stripping of [0x00] to empty d bytes.",
      wireTreeWhat =
        "v3 ErgoTree segregated SHeader constant with powDistance = 0 encoded as dLen = 1, [0x00]. " +
        "Accepted at parse and canonicalized to dLen = 0 on structural re-serialization (shrinking the tree size " +
        "VLQ by 1 byte; non-identity wire round-trip). SEPARATING.",
      evalWhat =
        "Global.deserializeTo[Header] on a v1 header with powDistance = 0 encoded as dLen = 1, [0x00]: " +
        "parses cleanly and returns the CHeader whose ErgoHeader.bytes retains the non-canonical consumed input " +
        "slice ending in 01 00 (ErgoHeader.scala:132-136,167-180; EvalCore.scala:175-177). SEPARATING: catches " +
        "eval encoders that re-serialize from struct instead of exposing retained header bytes."),
    Row("C", "v1_d_one", "01", accepts = true, identity = true,
      wireConstWhat =
        "v1 Header Constant with powDistance = 1 (dLen = 1, [0x01]). Accepted and round-trips byte-identically. CONTROL.",
      wireTreeWhat =
        "v3 ErgoTree segregated SHeader constant with powDistance = 1 (dLen = 1, [0x01]). Round-trips byte-identically. CONTROL.",
      evalWhat =
        "Global.deserializeTo[Header] on a v1 header with powDistance = 1 (dLen = 1, [0x01]). Accepts. CONTROL."),
    Row("D", "v1_d_max_2p255_minus_1", "7f" + "ff" * 31, accepts = true, identity = true,
      wireConstWhat =
        "v1 Header Constant with powDistance = 2^255 - 1 (32 bytes: 0x7f ff..ff, bitLength = 255). " +
        "Exact upper bound accepted by toSignedBigIntValueExact (ErgoHeader.scala:77). CONTROL: upper accept boundary.",
      wireTreeWhat =
        "v3 ErgoTree segregated SHeader constant with powDistance = 2^255 - 1 (32 bytes: 0x7f ff..ff). " +
        "Exact upper accept boundary of toSignedBigIntValueExact. CONTROL.",
      evalWhat =
        "Global.deserializeTo[Header] on a v1 header with powDistance = 2^255 - 1 (32 bytes: 0x7f ff..ff). " +
        "Exact upper accept boundary of toSignedBigIntValueExact. CONTROL."),
    Row("E", "v1_d_max_2p255_minus_1_lead0", "007f" + "ff" * 31, accepts = true, identity = false,
      wireConstWhat =
        "v1 Header Constant with powDistance = 2^255 - 1 padded with one leading zero byte (dLen = 33: 0x00 7f ff..ff). " +
        "fromUnsignedByteArray ignores the leading zero, bitLength is 255 so toSignedBigIntValueExact accepts, " +
        "and wire re-serialization strips the leading zero to dLen = 32 (non-identity wire round-trip). SEPARATING.",
      wireTreeWhat =
        "v3 ErgoTree segregated SHeader constant with powDistance = 2^255 - 1 padded with one leading zero byte " +
        "(dLen = 33: 0x00 7f ff..ff). Accepted at parse and stripped to dLen = 32 on structural re-serialization " +
        "(non-identity wire round-trip). SEPARATING.",
      evalWhat =
        "Global.deserializeTo[Header] on a v1 header with powDistance = 2^255 - 1 padded with one leading zero byte " +
        "(dLen = 33: 0x00 7f ff..ff): parses cleanly and returns the CHeader whose ErgoHeader.bytes retains the " +
        "non-canonical 33-byte d slice (ErgoHeader.scala:132-136,167-180; EvalCore.scala:175-177). SEPARATING."),
    Row("F", "v1_d_2p255_reject", "80" + "00" * 31, accepts = false, identity = false,
      wireConstWhat =
        "v1 Header Constant with powDistance = 2^255 (32 bytes: 0x80 00..00, bitLength = 256). " +
        "REFUSED by ErgoHeader.sigmaSerializer (ArithmeticException: BigInteger out of 256 bit range, " +
        "ErgoHeader.scala:77). SEPARATING: lower reject boundary of sigma-state's v1 powDistance parser.",
      wireTreeWhat =
        "v3 size-flagged ErgoTree carrying a segregated SHeader constant with powDistance = 2^255 (0x80 00..00). " +
        "REFUSED by ErgoHeader.sigmaSerializer (ArithmeticException: BigInteger out of 256 bit range): not a " +
        "ValidationException, so the size flag does NOT soft-fork degrade it. SEPARATING: lower reject boundary.",
      evalWhat =
        "Global.deserializeTo[Header] on a v1 header with powDistance = 2^255 (0x80 00..00): the outer v3 tree " +
        "parses cleanly and evaluation rejects inside ErgoHeader.sigmaSerializer with ArithmeticException " +
        "(BigInteger out of 256 bit range). SEPARATING: lower reject boundary.",
      cause = ArithOverflowCause),
    Row("G", "v1_d_2p256_reject", "01" + "00" * 32, accepts = false, identity = false,
      wireConstWhat =
        "v1 Header Constant with powDistance = 2^256 (33 bytes: 0x01 00..00, bitLength = 257). " +
        "REFUSED by ErgoHeader.sigmaSerializer (ArithmeticException: BigInteger out of 256 bit range). " +
        "SEPARATING: multi-byte overflow past 256 bits.",
      wireTreeWhat =
        "v3 size-flagged ErgoTree carrying a segregated SHeader constant with powDistance = 2^256 (0x01 00..00). " +
        "REFUSED by ErgoHeader.sigmaSerializer (ArithmeticException, not soft-fork degraded). SEPARATING.",
      evalWhat =
        "Global.deserializeTo[Header] on a v1 header with powDistance = 2^256 (33 bytes: 0x01 00..00): " +
        "evaluation rejects inside ErgoHeader.sigmaSerializer with ArithmeticException (BigInteger out of 256 bit range). " +
        "SEPARATING: multi-byte overflow past 256 bits.",
      cause = ArithOverflowCause)
  )

  private def wireVersion: Json =
    Json.obj("activated" -> Json.fromInt(V3.toInt), "ergoTree" -> Json.fromInt(V3.toInt))

  private def wireEntry(kind: String, row: Row, i: Int, bytesHex: String): Json = {
    val name = s"${row.slug}-${if (row.accepts) "accept" else "errored"}#$i"
    val desc = s"[${row.id}] ${if (kind == "Constant") row.wireConstWhat else row.wireTreeWhat}"
    if (row.accepts) {
      val canon = WireCanonicalize.canonicalize(kind, bytesHex, V3, V3)
      if (row.identity) {
        require(canon == bytesHex, s"$kind/${row.slug}: expected identity round-trip, got diff")
      } else {
        require(canon != bytesHex, s"$kind/${row.slug}: expected non-identity canonicalization, got identity")
        val canon2 = WireCanonicalize.canonicalize(kind, canon, V3, V3)
        require(canon2 == canon, s"$kind/${row.slug}: canonical output is not idempotent")
      }
      val fields = Seq(
        "name"        -> Json.fromString(name),
        "kind"        -> Json.fromString(kind),
        "source"      -> Json.fromString(Source),
        "description" -> Json.fromString(desc),
        "bytes_hex"   -> Json.fromString(bytesHex)
      ) ++ (if (canon != bytesHex) Seq("expected_bytes_hex" -> Json.fromString(canon)) else Seq.empty) ++
        Seq("version" -> wireVersion)
      Json.obj(fields: _*)
    } else {
      require(row.cause.nonEmpty, s"$kind/${row.slug}: refusal row must name its cause")
      val thrown =
        try {
          WireCanonicalize.canonicalize(kind, bytesHex, V3, V3)
          None
        } catch {
          case t: Throwable => Some(t)
        }
      thrown match {
        case None => sys.error(s"$kind/${row.slug}: expected reject (${row.cause}), got accept")
        case Some(t) =>
          val cs = causes(t)
          require(cs.exists(_.startsWith(row.cause)),
            s"$kind/${row.slug}: refused for another reason (want ${row.cause}): ${cs.mkString(" <- ")}")
      }
      Json.obj(
        "name"        -> Json.fromString(name),
        "kind"        -> Json.fromString(kind),
        "source"      -> Json.fromString(Source),
        "description" -> Json.fromString(desc),
        "bytes_hex"   -> Json.fromString(bytesHex),
        "error"       -> Json.fromString("errored"),
        "version"     -> wireVersion
      )
    }
  }

  private def wireEnvelope(op: String, entries: Seq[Json]): Json =
    Json.obj(
      "schema"     -> Json.fromString("santa-wire/v1"),
      "op"         -> Json.fromString(op),
      "blessed_by" -> Json.fromString(Stamp),
      "entries"    -> Json.arr(entries: _*)
    )

  def extractWire(): Map[String, Json] = {
    val constEntries = Rows.zipWithIndex.map { case (row, i) =>
      val constHex = "68" + v1HeaderHex(row.dBytesHex)
      wireEntry("Constant", row, i, constHex)
    }
    val treeEntries = Rows.zipWithIndex.map { case (row, i) =>
      val body = "0168" + v1HeaderHex(row.dBytesHex) + "0101"
      val treeHex = "1b" + vlq(body.length / 2) + body
      wireEntry("ErgoTree", row, i, treeHex)
    }
    Map(
      OpConstant -> wireEnvelope(OpConstant, constEntries),
      OpErgoTree -> wireEnvelope(OpErgoTree, treeEntries)
    )
  }

  def extractEval(): Map[String, Json] = {
    val entries = Rows.zipWithIndex.map { case (row, i) =>
      val hdrHex = v1HeaderHex(row.dBytesHex)
      val collBytes = "0e" + vlq(hdrHex.length / 2) + hdrHex
      val body = "dc6a04dd01" + collBytes + "68"
      val treeHex = "0b" + vlq(body.length / 2) + body
      val name = s"${row.slug}-${if (row.accepts) "accept" else "errored"}#$i"
      val script = s"[${row.id}] ${row.evalWhat}"
      if (row.accepts) {
        SpecExtract.authoredEntry(OpEval, script, treeHex, name, dummyInput, V3)
      } else {
        require(row.cause.nonEmpty, s"$name: refusal row must name its cause")
        EvalCore.evalAppliedOutcome(treeHex, dummyInput, V3)._2 match {
          case Right(vc) => sys.error(s"$name: must refuse at evaluation, got $vc")
          case Left(t) =>
            val cs = causes(t)
            require(cs.exists(_.startsWith(row.cause)),
              s"$name: refused for another reason (want ${row.cause}): ${cs.mkString(" <- ")}")
        }
        SpecExtract.authoredRejectEntry(OpEval, script, treeHex, name, dummyInput, V3)
      }
    }
    Map(OpEval -> SpecExtract.authoredEnvelope(OpEval, entries, Source)
      .mapObject(_.add("blessed_by", Json.fromString(Stamp))))
  }

  def writeVectors(wireOutDir: java.nio.file.Path, evalOutDir: java.nio.file.Path): Unit = {
    SpecExtract.writeStaging("AuthoredSHeaderV1PowDistance/wire", extractWire(), wireOutDir)
    SpecExtract.writeStaging("AuthoredSHeaderV1PowDistance/eval", extractEval(), evalOutDir)
  }
}
