package santa

// AuthoredTxContextHeaderLinkage - transaction-tier vectors pinning ErgoLikeContext's
// header-chain and preHeader.parentId invariants inside stateful transaction validation
// (sigma-state 6.0.7 ErgoLikeContext.scala:86-89; ergo-core 6.0.8 ErgoTransaction.scala:133,
// Header.scala:162-179, AutolykosSolution.scala:69,82-83; bcprov-jdk15to18 1.85.1):
//
//   1. Header-chain linkage (`ErgoLikeContext.scala:86-88`): when non-empty, `headers` must be
//      newest-first and parent-linked (`headers(i - 1).parentId == headers(i).id`), else
//      `IllegalArgumentException: requirement failed: Incorrect chain: ...`.
//   2. Best-header linkage (`ErgoLikeContext.scala:89`): when `headers` is non-empty,
//      `headers(0).id == preHeader.parentId`, else
//      `IllegalArgumentException: requirement failed: preHeader.parentId should be id of the best header`.
//   3. Node-to-sigma header projection (`Header.toSigma`, `Header.scala:162-179`):
//      `TxEngine.validateBytes` (`TxEngine.scala:132-136`, mirroring node ingest before
//      `UpcomingStateContext`) parses `headers_hex` with ergo-core's `HeaderSerializer` (no 2^255
//      v1 powDistance parse cap; `d = 0` canonicalizes to `01 00` via bcprov 1.85.1) and sets
//      `preHeader.parentId = headers.head.id` (the node ID), while `UpcomingStateContext.sigmaLastHeaders`
//      projects each header through `Header.toSigma` (`CHeader` with `_bytes = null`, so `.id` is derived
//      via `ErgoHeader.sigmaSerializer`, where v1 `d = 0` canonicalizes to empty bytes `00` and
//      v1 `d = 2^255` writes the same 32 unsigned bytes `20 80 00..00`).
//      - v1 `d = 2^255`: node parse succeeds and `nodeId == sigmaId` -> accepts.
//      - v1 `d = 0` at head (both canonical `01 00` and non-canonical `00` input wire bytes):
//        `preHeader.parentId` (nodeId over `01 00`) != `CONTEXT.HEADERS(0).id` (sigmaId over `00`)
//        -> rejects with `preHeader.parentId should be id of the best header`.
//      - v1 `d = 0` at index 1 behind a v4 child: linked to `nodeId` rejects (`Incorrect chain:`),
//        while linked to `sigmaId` accepts.
//   4. Ordering before input-spend short-circuits (`ErgoTransaction.scala:133-138`):
//      `ErgoContext` is constructed before `verifier.verify` enters either the storage-rent branch
//      (`ErgoInterpreter.scala:72-84`) or `checkSoftForkCondition` (`Interpreter.scala:298-331`),
//      so broken header linkage and v1 `d = 0` head mismatch reject both storage-rent spends and
//      unverified soft-fork spends (`blockVersion = 5`, activated 4).

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, StandardCopyOption}

import io.circe.Json
import scorex.crypto.authds.{ADDigest, ADKey}
import scorex.crypto.hash.{Blake2b256, Digest32}
import scorex.util.ModifierId
import scorex.util.encode.Base16
import sigma.VersionContext
import sigma.ast.ShortConstant
import sigma.interpreter.{ContextExtension, ProverResult}
import org.ergoplatform.{DataInput, ErgoBox, ErgoLikeTransaction, Input}
import org.ergoplatform.mining.AutolykosSolution
import org.ergoplatform.modifiers.history.header.{Header, HeaderSerializer}
import org.ergoplatform.wallet.boxes.ErgoBoxSerializer
import santa.runner.TxEngine

import RentFixtures._

object AuthoredTxContextHeaderLinkage {
  val Path = "transaction/any/authored/context-header-linkage.json"
  val BlessedBy = "jvm:ergo-core-6.0.8-validateStateful"

  private val V = 1000000000L
  private val H = AuthoredTxStorageRent.H
  private val PlainTree = "0008d3"
  private val ScriptCost = 12105L
  private val RentCost = 12150L
  private val UnverifiedCost = 12100L

  private val NBits = 117440512L
  private val BaseTs = 1690000000000L
  private val minerPk = org.ergoplatform.mining.group.generator

  private val IncorrectChainReason = "Incorrect chain:"
  private val ParentMismatchReason = "preHeader.parentId should be id of the best header"

  private def b(h: String): Array[Byte] = Base16.decode(h).get

  private def paramsAt(blockVersion: Int): Json =
    if (blockVersion == 4) AuthoredTxStorageRent.params
    else AuthoredTxStorageRent.params.mapObject(_.add("blockVersion", Json.fromInt(blockVersion)))

  /** Mirror TxEngine.scala:132-134: set preHeader.parentId to headers.head.id (node ID) or GenesisParentId. */
  private def preHeaderFor(headersHex: Seq[String]): Json = {
    val parentId = headersHex.headOption
      .map(h => HeaderSerializer.parseBytes(b(h)).id)
      .getOrElse(Header.GenesisParentId)
    AuthoredTxStorageRent.preHeader.mapObject(_.add("parentId", Json.fromString(parentId)))
  }

  private def buildV1Header(
      label: String,
      height: Int,
      parentId: ModifierId,
      d: BigInt,
      wireDBytesHexOverride: Option[String] = None
  ): (Header, String) = {
    val hdr = Header(
      version          = Header.InitialVersion,
      parentId         = parentId,
      ADProofsRoot     = Digest32 @@ digest(s"$label:adproofs"),
      stateRoot        = ADDigest @@ (digest(s"$label:state") :+ 0.toByte),
      transactionsRoot = Digest32 @@ digest(s"$label:txs"),
      timestamp        = BaseTs + (height - (H - 10)).toLong * 120000L,
      nBits            = NBits,
      height           = height,
      extensionRoot    = Digest32 @@ digest(s"$label:extension"),
      powSolution      = AutolykosSolution(minerPk, minerPk, digest(s"$label:nonce").take(8), d),
      votes            = Array[Byte](0, 0, 0),
      unparsedBytes    = Array.emptyByteArray
    )
    val canonBytes = HeaderSerializer.toBytes(hdr)
    val wireHex = wireDBytesHexOverride match {
      case None => hex(canonBytes)
      case Some(dOverrideHex) =>
        val canonHex = hex(canonBytes)
        val canonicalDBytes = org.bouncycastle.util.BigIntegers.asUnsignedByteArray(d.bigInteger)
        val canonicalTail = "%02x".format(canonicalDBytes.length) + hex(canonicalDBytes)
        require(canonHex.endsWith(canonicalTail),
          s"$label: expected canonical tail $canonicalTail, got ${canonHex.takeRight(canonicalTail.length)}")
        canonHex.dropRight(canonicalTail.length) + "%02x".format(dOverrideHex.length / 2) + dOverrideHex
    }
    val parsed = HeaderSerializer.parseBytes(b(wireHex))
    require(parsed.id == hdr.id, s"$label: parsed id must match canonical Header id")
    require(parsed.powSolution.d == d, s"$label: parsed d mismatch")
    (parsed, wireHex)
  }

  private def buildV4Header(label: String, height: Int, parentId: ModifierId): (Header, String) = {
    val hdr = Header(
      version          = 4.toByte,
      parentId         = parentId,
      ADProofsRoot     = Digest32 @@ digest(s"$label:adproofs"),
      stateRoot        = ADDigest @@ (digest(s"$label:state") :+ 0.toByte),
      transactionsRoot = Digest32 @@ digest(s"$label:txs"),
      timestamp        = BaseTs + (height - (H - 10)).toLong * 120000L,
      nBits            = NBits,
      height           = height,
      extensionRoot    = Digest32 @@ digest(s"$label:extension"),
      powSolution      = AutolykosSolution(minerPk, AutolykosSolution.wForV2,
                           digest(s"$label:nonce").take(8), AutolykosSolution.dForV2),
      votes            = Array[Byte](0, 0, 0),
      unparsedBytes    = Array.emptyByteArray
    )
    (hdr, hex(HeaderSerializer.toBytes(hdr)))
  }

  private def sigmaIdOf(hdr: Header): ModifierId =
    scorex.util.bytesToId(Header.toSigma(hdr).id.toArray)

  private def boxBytes(label: String, tree: String, height: Int, value: Long = V): Array[Byte] = {
    val plain = hex(VersionContext.withVersions(3, 3) { ErgoBox.sigmaSerializer.toBytes(box(label, value, height)) })
    val at = hex(vlqU32(value)).length
    require(plain.substring(at).startsWith(PlainTree), s"unexpected box layout $plain")
    b(plain.take(at) + tree + plain.drop(at + PlainTree.length))
  }

  private def idOf(raw: Array[Byte]): ADKey = {
    val id = ADKey @@ (Blake2b256.hash(raw): Array[Byte])
    require(java.util.Arrays.equals(ErgoBoxSerializer.parseBytes(raw).id, id), s"box id of ${hex(raw)}")
    id
  }

  private def spendTx(raw: Array[Byte], extension: ContextExtension = ext(),
                      outValue: Long = V, outHeight: Int = 1): Array[Byte] =
    txBytes(new ErgoLikeTransaction(
      IndexedSeq(Input(idOf(raw), ProverResult(Array.emptyByteArray, extension))),
      IndexedSeq.empty[DataInput],
      IndexedSeq(candidate(outValue, outHeight))))

  /** Expired sigmaProp(false) box whose value equals its exact storage fee (dust rent spend). */
  private def falseRentDustBox(label: String): ErgoBox = {
    var v = StorageFeeFactor.toLong * 44
    var bx = box(label, v, 0, tree = FalseTree)
    var guard = 0
    while (bx.value != trueStorageFee(bx)) {
      v = trueStorageFee(bx)
      bx = box(label, v, 0, tree = FalseTree)
      guard += 1
      require(guard < 10, s"$label: value/fee fixpoint did not converge")
    }
    require(jvmStorageFee(bx).toLong == trueStorageFee(bx), s"$label: unexpected fee wrap")
    bx
  }

  private def entry(
      slug: String,
      description: String,
      txRaw: Array[Byte],
      inRaw: Array[Byte],
      headersHex: Seq[String],
      blockVersion: Int,
      want: Either[String, Long],
      ergoTreeVersion: Int = 0
  ): Json = {
    val preHeader = preHeaderFor(headersHex)
    val parameters = paramsAt(blockVersion)
    val v = TxEngine.validateBytes(hex(txRaw), Seq(hex(inRaw)), Nil, headersHex, preHeader, parameters)
    want match {
      case Right(cost) =>
        require(v.valid && v.cost.contains(cost),
          s"$slug: want valid at cost $cost, got valid=${v.valid} cost=${v.cost} reason=${v.reason.getOrElse("")}")
      case Left(reason) =>
        require(!v.valid && v.reason.exists(_.contains(reason)),
          s"$slug: want invalid containing '$reason', got valid=${v.valid} reason=${v.reason.getOrElse("")}")
    }
    Json.obj(
      "name"                 -> Json.fromString(slug),
      "source"               -> Json.fromString(s"santa:authored-tx-context-header-linkage:$slug"),
      "description"          -> Json.fromString(description),
      "tx_bytes_hex"         -> Json.fromString(hex(txRaw)),
      "input_boxes_hex"      -> Json.arr(Json.fromString(hex(inRaw))),
      "data_input_boxes_hex" -> Json.arr(),
      "headers_hex"          -> Json.arr(headersHex.map(Json.fromString): _*),
      "preHeader"            -> preHeader,
      "parameters"           -> parameters,
      "context"              -> Json.obj("height" -> Json.fromInt(H)),
      "version"              -> Json.obj(
        "activated" -> Json.fromInt((blockVersion - 1).toByte.toInt),
        "ergoTree"  -> Json.fromInt(ergoTreeVersion)),
      "expected"             -> Json.obj(
        "valid"  -> Json.fromBoolean(v.valid),
        "cost"   -> v.cost.map(Json.fromLong).getOrElse(Json.Null),
        "reason" -> v.reason.map(Json.fromString).getOrElse(Json.Null)))
  }

  private def entries: Seq[Json] = {
    val h0 = AuthoredTxStorageRent.headersHex(0)
    val h1 = AuthoredTxStorageRent.headersHex(1)
    val h2 = AuthoredTxStorageRent.headersHex(2)
    val linkedPair = Seq(h0, h1)
    val reversedPair = Seq(h1, h0)
    val skippedPair = Seq(h0, h2)

    val dummyParent: ModifierId = scorex.util.bytesToId(digest("santa:ctx-hdr:v1-parent"))
    val (v1D1Hdr, v1D1Hex) = buildV1Header("santa:ctx-hdr:v1-d1", H - 1, dummyParent, BigInt(1))
    val (v1D2p255Hdr, v1D2p255Hex) = buildV1Header("santa:ctx-hdr:v1-d2p255", H - 1, dummyParent, BigInt(1) << 255)
    val (v1D0CanonHdr, v1D0CanonHex) = buildV1Header("santa:ctx-hdr:v1-d0-canon", H - 1, dummyParent, BigInt(0))
    val (v1D0NonCanonHdr, v1D0NonCanonHex) =
      buildV1Header("santa:ctx-hdr:v1-d0-noncanon", H - 1, dummyParent, BigInt(0), wireDBytesHexOverride = Some(""))

    require(v1D0CanonHex.endsWith("0100"), "canonical node v1 d=0 must end with 0100")
    require(v1D0NonCanonHex.endsWith("00") && !v1D0NonCanonHex.endsWith("0100"),
      "non-canonical sigma v1 d=0 must end with 00")
    require(sigmaIdOf(v1D1Hdr) == v1D1Hdr.id, "v1 d=1 nodeId and sigmaId must match")
    require(sigmaIdOf(v1D2p255Hdr) == v1D2p255Hdr.id, "v1 d=2^255 nodeId and sigmaId must match")
    require(sigmaIdOf(v1D0CanonHdr) != v1D0CanonHdr.id, "v1 d=0 canonical nodeId and sigmaId must differ")
    require(sigmaIdOf(v1D0NonCanonHdr) != v1D0NonCanonHdr.id, "v1 d=0 non-canonical nodeId and sigmaId must differ")

    val (v1D0ParentHdr, v1D0ParentHex) = buildV1Header("santa:ctx-hdr:v1-d0-parent", H - 2, dummyParent, BigInt(0))
    val v1D0ParentSigmaId = sigmaIdOf(v1D0ParentHdr)
    require(v1D0ParentSigmaId != v1D0ParentHdr.id, "v1 d=0 parent nodeId and sigmaId must differ")
    val (_, v4ChildNodeLinkedHex) = buildV4Header("santa:ctx-hdr:v4-child-node-link", H - 1, v1D0ParentHdr.id)
    val (_, v4ChildSigmaLinkedHex) = buildV4Header("santa:ctx-hdr:v4-child-sigma-link", H - 1, v1D0ParentSigmaId)

    // 1. Plain sigmaProp(true) spend (00 08 d3)
    val plainBox = boxBytes("santa:ctx-hdr:plain", PlainTree, 1)
    val plainTx = spendTx(plainBox)

    // 2. Expired sigmaProp(false) dust storage-rent spend (00 08 d2, var 127 = Short(0))
    val rentBox = falseRentDustBox("santa:ctx-hdr:rent-false-dust")
    val rentBoxRaw = rentBox.bytes
    val rentVar = ext(StorageIndexVarId -> ShortConstant(0))
    val rentTx = spendTx(rentBoxRaw, extension = rentVar, outValue = rentBox.value, outHeight = H)

    // 3. Unverified soft-fork spend: v4 sized sigmaProp(false) (0c 02 08 d2) at blockVersion = 5 (activated 4)
    val softForkBox = boxBytes("santa:ctx-hdr:softfork-v4-false", "0c0208d2", 1)
    val softForkTx = spendTx(softForkBox)

    Seq(
      // --- Ordinary sigmaProp(true) script spends ---
      entry("linked-v4-pair-accept",
        "Control: two newest-first parent-linked v4 headers with preHeader.parentId == headers(0).id. " +
        "Satisfies ErgoLikeContext.scala:86-89; plain sigmaProp(true) spend accepts at cost 12105.",
        plainTx, plainBox, linkedPair, 4, Right(ScriptCost)),

      entry("empty-headers-genesis-parent-accept",
        "Control: empty headers_hex with preHeader.parentId == Header.GenesisParentId (32 zero bytes). " +
        "The headers.isEmpty guards at ErgoLikeContext.scala:85,89 short-circuit and the chain loop at " +
        "ErgoLikeContext.scala:86-88 performs zero iterations; plain spend accepts at cost 12105.",
        plainTx, plainBox, Nil, 4, Right(ScriptCost)),

      entry("v1-d1-head-accept",
        "Control: single v1 header with powDistance d = 1 (wire tail 01 01). Node HeaderSerializer and " +
        "Header.toSigma produce identical IDs, so preHeader.parentId == headers(0).id holds; accepts at cost 12105.",
        plainTx, plainBox, Seq(v1D1Hex), 4, Right(ScriptCost)),

      entry("v1-d2p255-wide-head-accept",
        "Single v1 header with powDistance d = 2^255 (32 unsigned bytes 80 00..00). Node HeaderSerializer parses " +
        "d = 2^255 without the signed-256 cap, and Header.toSigma serializes the same 32 unsigned bytes, so " +
        "nodeId == sigmaId and the spend accepts at cost 12105. A runner that parses headers_hex with sigma-state " +
        "HeaderSerializer rejects the header before reaching a verdict.",
        plainTx, plainBox, Seq(v1D2p255Hex), 4, Right(ScriptCost)),

      entry("broken-header-chain-reversed-reject",
        "Two valid v4 headers in reversed oldest-first order [h1, h0] where headers(0).parentId != headers(1).id. " +
        "ErgoLikeContext.scala:87 rejects with 'Incorrect chain:'.",
        plainTx, plainBox, reversedPair, 4, Left(IncorrectChainReason)),

      entry("broken-header-chain-skipped-reject",
        "Two valid v4 headers with a skipped block [h0, h2] where headers(0).parentId == h1.id != h2.id. " +
        "ErgoLikeContext.scala:87 rejects with 'Incorrect chain:'.",
        plainTx, plainBox, skippedPair, 4, Left(IncorrectChainReason)),

      entry("v1-d0-canonical-node-parent-mismatch-reject",
        "Single v1 header with powDistance d = 0 encoded in canonical node form (wire tail 01 00). " +
        "HeaderSerializer sets preHeader.parentId to nodeId (hashed over 01 00 via bcprov 1.85.1), while " +
        "Header.toSigma constructs CHeader with _bytes = null so CONTEXT.HEADERS(0).id is sigmaId (hashed over " +
        "empty bytes 00). ErgoLikeContext.scala:89 rejects with 'preHeader.parentId should be id of the best header'.",
        plainTx, plainBox, Seq(v1D0CanonHex), 4, Left(ParentMismatchReason)),

      entry("v1-d0-noncanon-sigma-parent-mismatch-reject",
        "Single v1 header with powDistance d = 0 encoded in non-canonical node / sigma form (wire tail 00). " +
        "HeaderSerializer parses d = 0 and computes canonical nodeId over 01 00 for preHeader.parentId, while " +
        "Header.toSigma derives sigmaId over 00. ErgoLikeContext.scala:89 still rejects with " +
        "'preHeader.parentId should be id of the best header'.",
        plainTx, plainBox, Seq(v1D0NonCanonHex), 4, Left(ParentMismatchReason)),

      entry("v1-d0-nonhead-node-link-reject",
        "Two headers [v4Child, v1D0] where v4Child.parentId equals v1D0's canonical nodeId (hashed over 01 00) " +
        "and preHeader.parentId == v4Child.id. Because Header.toSigma projects every header in sigmaLastHeaders, " +
        "headers(1).id is v1D0's sigmaId (hashed over 00) != v4Child.parentId. ErgoLikeContext.scala:87 rejects " +
        "with 'Incorrect chain:'.",
        plainTx, plainBox, Seq(v4ChildNodeLinkedHex, v1D0ParentHex), 4, Left(IncorrectChainReason)),

      entry("v1-d0-nonhead-sigma-link-accept",
        "Twin of v1-d0-nonhead-node-link-reject: [v4Child, v1D0] where v4Child.parentId equals v1D0's sigmaId " +
        "(hashed over 00) and preHeader.parentId == v4Child.id. headers(0).parentId == Header.toSigma(headers(1)).id " +
        "holds, so ErgoLikeContext accepts at cost 12105.",
        plainTx, plainBox, Seq(v4ChildSigmaLinkedHex, v1D0ParentHex), 4, Right(ScriptCost)),

      // --- Storage-rent ordering: ErgoContext fires BEFORE ErgoInterpreter.verify (storage rent) ---
      entry("storage-rent-linked-control-accept",
        "Control: expired sigmaProp(false) dust box (value == storage fee, creationHeight 0, height StoragePeriod, " +
        "empty proof, var 127 = Short(0)) under two linked v4 headers. Storage rent succeeds at cost 12150.",
        rentTx, rentBoxRaw, linkedPair, 4, Right(RentCost)),

      entry("storage-rent-broken-chain-reject",
        "Same expired sigmaProp(false) storage-rent tx under skipped headers [h0, h2]. ErgoTransaction.verifyInput " +
        "constructs ErgoContext before calling ErgoInterpreter.verify (ErgoTransaction.scala:133-138), so " +
        "ErgoLikeContext.scala:87 rejects with 'Incorrect chain:' before the storage-rent branch runs.",
        rentTx, rentBoxRaw, skippedPair, 4, Left(IncorrectChainReason)),

      entry("storage-rent-v1-d0-parent-mismatch-reject",
        "Same expired sigmaProp(false) storage-rent tx under a single canonical v1 d = 0 head header (01 00). " +
        "ErgoLikeContext.scala:89 rejects with 'preHeader.parentId should be id of the best header' before the " +
        "storage-rent branch runs.",
        rentTx, rentBoxRaw, Seq(v1D0CanonHex), 4, Left(ParentMismatchReason)),

      // --- Unverified soft-fork ordering: ErgoContext fires BEFORE checkSoftForkCondition ---
      entry("unverified-softfork-linked-control-accept",
        "Control: v4 sized sigmaProp(false) tree (0c 02 08 d2) spent at parameters.blockVersion = 5 (activated 4 > " +
        "max supported 3) under two linked v4 headers. Accepted unverified at initial cost 12100.",
        softForkTx, softForkBox, linkedPair, 5, Right(UnverifiedCost), ergoTreeVersion = 4),

      entry("unverified-softfork-broken-chain-reject",
        "Same v4 sigmaProp(false) unverified soft-fork tx (parameters.blockVersion = 5, activated 4) under skipped " +
        "headers [h0, h2]. ErgoContext is constructed before checkSoftForkCondition (ErgoTransaction.scala:133-138), " +
        "so ErgoLikeContext.scala:87 rejects with 'Incorrect chain:'.",
        softForkTx, softForkBox, skippedPair, 5, Left(IncorrectChainReason), ergoTreeVersion = 4),

      entry("unverified-softfork-v1-d0-parent-mismatch-reject",
        "Same v4 sigmaProp(false) unverified soft-fork tx (parameters.blockVersion = 5, activated 4) under a single " +
        "canonical v1 d = 0 head header (01 00). ErgoLikeContext.scala:89 rejects with " +
        "'preHeader.parentId should be id of the best header' before checkSoftForkCondition.",
        softForkTx, softForkBox, Seq(v1D0CanonHex), 5, Left(ParentMismatchReason), ergoTreeVersion = 4)
    )
  }

  private def envelope(es: Seq[Json]): Json = Json.obj(
    "schema"     -> Json.fromString("santa-transaction/v1"),
    "op"         -> Json.fromString("tx:authored:context-header-linkage"),
    "blessed_by" -> Json.fromString(BlessedBy),
    "entries"    -> Json.arr(es: _*))

  def blessAll(): Seq[(String, Json)] = Seq(Path -> envelope(entries))

  def writeVectors(blessed: Seq[(String, Json)], vectorsRoot: Path): Unit =
    blessed.foreach { case (rel, env) =>
      val target = vectorsRoot.resolve(rel)
      Files.createDirectories(target.getParent)
      val tmp = Files.createTempFile(target.getParent, target.getFileName.toString + ".", ".tmp")
      try {
        Files.write(tmp, (env.spaces2 + "\n").getBytes(StandardCharsets.UTF_8))
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
      } catch {
        case t: Throwable =>
          Files.deleteIfExists(tmp)
          throw t
      }
    }
}
