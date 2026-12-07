package santa

// Authored NiPoPoW vectors pinning ergo-core 6.0.8 node HeaderSerializer / AutolykosV1SolutionSerializer
// behavior on v1 powDistance (AutolykosSolution.scala:7,69,82-83; Header.scala:62; bcprov-jdk15to18 1.85.1):
//
//   1. Parse bound split vs sigma-state: ergo-core parses v1 powDistance via
//      `BigInt(BigIntegers.fromUnsignedByteArray(r.getBytes(dBytesLength)))` with NO 2^255 signed-256
//      parse cap (unlike ErgoHeader.sigmaSerializer's toSignedBigIntValueExact), so v1 headers with
//      d = 2^255 (h=3) and d = 2^256 (h=4) parse cleanly on the node layer and enter interlinks/proofs.
//   2. Zero encoding split vs sigma-state: ergo-core imports org.bouncycastle.util.BigIntegers from
//      bcprov-jdk15to18 1.85.1, whose asUnsignedByteArray(BigInteger.ZERO) preserves the single 0x00
//      byte (returning [0x00]), so canonical node v1 d = 0 serializes as dLen = 1, [0x00] (01 00).
//      - h=1 (genesis) carries d = 0 encoded on input as dLen = 0 (00); HeaderSerializer parses it
//        and derives genesis.id + serialized proof header bytes using the canonical 01 00 form.
//      - h=6 (tip) carries d = 0 encoded on input as dLen = 1 (01 00) and stays 01 00 in suffixTail.
//   3. Leading-zero canonicalization: h=5 carries d = 2^255 - 1 padded with a leading zero byte
//      (dLen = 33: 0x00 7f ff..ff); HeaderSerializer strips the leading zero to 32 bytes when
//      computing header.id and serializing the proof.

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, StandardCopyOption}

import io.circe.Json
import io.circe.syntax._
import org.ergoplatform.mining.AutolykosSolution
import org.ergoplatform.modifiers.history.extension.ExtensionCandidate
import org.ergoplatform.modifiers.history.header.{Header, HeaderSerializer}
import org.ergoplatform.modifiers.history.popow._
import org.ergoplatform.settings.ChainSettingsReader
import scorex.crypto.authds.ADDigest
import scorex.crypto.hash.Digest32
import scorex.util.{ModifierId, idToBytes}
import scorex.util.encode.Base16
import sigma.crypto.CryptoConstants

object AuthoredNipopowV1PowDistance {
  private val ChainConf = "src/test/resources/chain-fakepow.conf"
  private val OutputDir = "../vectors/nipopow/any/authored"
  val FileName          = "NipopowProve.v1_pow_distance.json"

  private val Schema    = "santa-nipopow/v1"
  private val BlessedBy = "jvm:ergo-core-6.0.8"

  private val EmptyDigest32: Digest32 = Digest32 @@ Array.fill(32)(0: Byte)
  private val EmptyStateRoot: ADDigest = ADDigest @@ Array.fill(33)(0: Byte)
  private val VotesZero: Array[Byte] = Array.fill(3)(0: Byte)
  private val NonceFixed: Array[Byte] = Array[Byte](0, 0, 0, 0, 0, 0, 0x31, 0x05)
  private val GenPt = CryptoConstants.dlogGroup.generator

  private def hx(bs: Array[Byte]): String = Base16.encode(bs).toLowerCase

  /** Build a v1 Header with the requested `d`, then optionally override its wire `d` encoding
    * (e.g. non-canonical `dLen = 0` for d = 0, or leading-zero padded `0x00 7f ff..ff`). */
  private def buildV1Header(
      height: Int,
      parentId: ModifierId,
      extDigest: Digest32,
      nBits: Long,
      ts: Long,
      d: BigInt,
      wireDBytesHexOverride: Option[String] = None
  ): (Header, String) = {
    val sol = AutolykosSolution(GenPt, GenPt, NonceFixed, d)
    val rawHdr = Header(
      version = Header.InitialVersion,
      parentId = parentId,
      ADProofsRoot = EmptyDigest32,
      stateRoot = EmptyStateRoot,
      transactionsRoot = EmptyDigest32,
      timestamp = ts,
      nBits = nBits,
      height = height,
      extensionRoot = extDigest,
      powSolution = sol,
      votes = VotesZero,
      unparsedBytes = Array.emptyByteArray
    )
    val canonBytes = HeaderSerializer.toBytes(rawHdr)
    val wireHex = wireDBytesHexOverride match {
      case None => hx(canonBytes)
      case Some(dOverrideHex) =>
        val canonHex = hx(canonBytes)
        // For canonical d = 0, ergo-core/bcprov 1.85.1 ends with 0100; for 2^255-1 it ends with 207fff..ff.
        val canonicalDBytes = org.bouncycastle.util.BigIntegers.asUnsignedByteArray(d.bigInteger)
        val canonicalTail = "%02x".format(canonicalDBytes.length) + hx(canonicalDBytes)
        require(canonHex.endsWith(canonicalTail),
          s"h=$height: expected canonical tail $canonicalTail, got ${canonHex.takeRight(canonicalTail.length)}")
        canonHex.dropRight(canonicalTail.length) + "%02x".format(dOverrideHex.length / 2) + dOverrideHex
    }
    // Re-parse through ergo-core's HeaderSerializer.parseBytes (exact NipopowEngine path)
    // to prove the wire bytes parse and derive the identical canonical Header + id.
    val parsed = HeaderSerializer.parseBytes(Base16.decode(wireHex).get)
    require(parsed.id == rawHdr.id, s"h=$height: parsed id must match canonical Header id")
    require(parsed.powSolution.d == d, s"h=$height: parsed d mismatch")
    (parsed, wireHex)
  }

  def buildDocument(): Json = {
    val cs = ChainSettingsReader.read(ChainConf).getOrElse(sys.error(s"Failed to read $ChainConf"))
    val nipopow = new NipopowAlgos(cs)
    val nBits = cs.initialNBits

    val two255: BigInt = BigInt(1) << 255
    val two256: BigInt = BigInt(1) << 256
    val max255: BigInt = two255 - 1

    // Six v1 headers covering all node HeaderSerializer v1 powDistance boundaries:
    //   h=1 (genesis): d = 0, input dLen = 0 (00) -> proves node parses 00 and hashes/serializes 01 00
    //   h=2: d = 2^255 - 1 (upper sigma-state accept control)
    //   h=3: d = 2^255 (ACCEPTED by ergo-core HeaderSerializer, rejected by sigma-state)
    //   h=4: d = 2^256 (ACCEPTED by ergo-core HeaderSerializer, rejected by sigma-state)
    //   h=5: d = 2^255 - 1 with leading zero (dLen = 33: 00 7f ff..ff -> stripped on id + proof)
    //   h=6 (tip): d = 0, input dLen = 1 (01 00) -> proves node preserves 01 00 in suffixTail
    val specs: Seq[(BigInt, Option[String])] = Seq(
      (BigInt(0), Some("")),
      (max255, None),
      (two255, None),
      (two256, None),
      (max255, Some("007f" + "ff" * 31)),
      (BigInt(0), Some("00"))
    )

    val popowHeaders = new Array[PoPowHeader](specs.length)
    val wireHexes = new Array[String](specs.length)

    // h = 1 (genesis)
    val emptyExt = ExtensionCandidate(Seq.empty)
    val (genesis, genesisHex) = buildV1Header(
      height = 1,
      parentId = Header.GenesisParentId,
      extDigest = emptyExt.digest,
      nBits = nBits,
      ts = 1700000000000L,
      d = specs(0)._1,
      wireDBytesHexOverride = specs(0)._2
    )
    require(genesisHex.endsWith("00") && !genesisHex.endsWith("0100"), "h=1 input must use dLen=0")
    require(hx(HeaderSerializer.toBytes(genesis)).endsWith("0100"), "ergo-core must serialize v1 d=0 as 0100")

    val genesisInterlinks: Seq[ModifierId] = Seq(genesis.id)
    val genesisExt = ExtensionCandidate(NipopowAlgos.packInterlinks(genesisInterlinks))
    val genesisProof = NipopowAlgos.proofForInterlinkVector(genesisExt)
      .getOrElse(sys.error("Failed to build genesis interlink proof"))
    popowHeaders(0) = PoPowHeader(genesis, genesisInterlinks, genesisProof)
    wireHexes(0) = genesisHex

    for (i <- 1 until specs.length) {
      val prev = popowHeaders(i - 1)
      val interlinks = nipopow.updateInterlinks(prev.header, prev.interlinks)
      val ext = ExtensionCandidate(NipopowAlgos.packInterlinks(interlinks))
      val (hdr, hex) = buildV1Header(
        height = i + 1,
        parentId = prev.header.id,
        extDigest = ext.digest,
        nBits = nBits,
        ts = 1700000000000L + i * 120000L,
        d = specs(i)._1,
        wireDBytesHexOverride = specs(i)._2
      )
      val proof = NipopowAlgos.proofForInterlinkVector(ext)
        .getOrElse(sys.error(s"Failed to build interlink proof at height ${hdr.height}"))
      popowHeaders(i) = PoPowHeader(hdr, interlinks, proof)
      wireHexes(i) = hex
    }

    val chain = popowHeaders.toSeq
    val serializer = new NipopowProofSerializer(nipopow)
    val proofM2K2 = PoPowParams(2, 2, continuous = false)
      .flatMap(nipopow.prove(chain)(_))
      .getOrElse(sys.error("prove(m=2, k=2) failed on v1 powDistance chain"))
    val proofBytes = serializer.toBytes(proofM2K2)

    val chainJson = chain.zip(wireHexes).map { case (ph, hex) =>
      val interlinksArr = ph.interlinks.map(id => hx(idToBytes(id)).asJson)
      Json.obj(
        "height" -> ph.header.height.asJson,
        "headerHex" -> hex.asJson,
        "interlinks" -> Json.arr(interlinksArr: _*)
      )
    }

    Json.obj(
      "schema" -> Schema.asJson,
      "blessed_by" -> BlessedBy.asJson,
      "chain" -> Json.arr(chainJson: _*),
      "entries" -> Json.arr(
        Json.obj(
          "name" -> "interlinks".asJson,
          "kind" -> "nipopow_interlinks".asJson,
          "source" -> "santa:authored:v1-pow-distance".asJson,
          "expected" -> Json.obj()
        ),
        Json.obj(
          "name" -> "prove-m2-k2-tip".asJson,
          "kind" -> "nipopow_prove".asJson,
          "source" -> "santa:authored:v1-pow-distance".asJson,
          "payload" -> Json.obj(
            "m" -> 2.asJson,
            "k" -> 2.asJson,
            "headerId" -> Json.Null
          ),
          "expected" -> Json.obj("proofHex" -> hx(proofBytes).asJson)
        )
      )
    )
  }

  def writeVector(doc: Json = buildDocument()): File = {
    val rendered = (doc.spaces2.replaceAll("(?m)[ \\t]+$", "") + "\n").getBytes(StandardCharsets.UTF_8)
    val outDir = new File(OutputDir).toPath
    Files.createDirectories(outDir)
    val outPath = outDir.resolve(FileName)
    val tmpPath = Files.createTempFile(outDir, FileName + ".", ".tmp")
    try {
      Files.write(tmpPath, rendered)
      Files.move(tmpPath, outPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
      Files.deleteIfExists(tmpPath)
    }
    outPath.toFile
  }
}
