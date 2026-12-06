package santa

// Authored eval vectors: AvlTree rows from the evidence posted on sigma-rust #893, #894 and #1051, hand-encoded trees
// whose verdicts the corpus did not pin yet. Every tree is built here the way that evidence's `rows.py` builds it
// (opcodes from sigmastate `OpCodes.scala`, constants inline; two untaken branches hold a `getVar`, never evaluated),
// from the reference's own AVL+ prover, and blessed through the reference. The test pins every one to the bytes the
// published `rows.py` produces (row ids beside each).
//
//   AvlTree.updateDigest_any_length_v6 ({activated 3}): `updateDigest` stores any `Coll[Byte]` (`CAvlTree.updateDigest`),
//     and the rest of the AvlTree surface reads that tree as it is. The v5 family `AvlTree.updateDigest_any_length`
//     pins the store and the read-back at activated 2, and `AvlTree.digest_any_collection_v6` pins `Global.serialize`
//     of such a tree (the digest written raw, `d ++ 07 20 00`) and `updateOperations` keeping it. These rows go on from
//     there at activated 3:
//     - `Global.deserializeTo[AvlTree]` of those raw bytes reads a 33-byte digest: for a 1-byte digest the bytes run
//       out (errored); for a 34-byte one it returns a tree whose digest is not `d` (false; the row checks only that);
//     - `contains` on a 34-byte digest is false (the verifier is not built, and `contains` maps that to false);
//     - `insert` on a 1-byte digest fails (the same insert and proof over the tree's own 33-byte digest succeed): None
//       at tree version 3, an error below it (the tree-version gate on an operation's failure);
//     - `updateOperations` keeps a 1-byte digest, beside the `digest_any_collection_v6` rows (`.size` there, `==` here).
//
//   AvlTree.unsupported_eval_nodes_untaken_v6 ({activated 3}): `TreeLookup` and `CreateAvlTree` have no `eval`
//     (`AvlTree.unsupported_eval_nodes_v6` pins their errors), but they parse, so a tree that holds one in a branch
//     never taken is spent: `if (false) <node>… else true` is true. CreateAvlTree is read as four values, the fourth an
//     `Option[Int]` EXPRESSION: a constant `None` (v3, size-flagged), `getVar[Int](1)` (v0, unsized: rule 1009 bars an
//     `Option` constant there) and `getVar[Option[Int]](2).get` (v3). A reader that takes three values and an option
//     tag cannot read these trees at all.

import io.circe.Json
import scorex.crypto.authds.avltree.batch.{BatchAVLProver, Insert, Lookup}
import scorex.crypto.authds.{ADKey, ADValue}
import scorex.crypto.hash.{Blake2b256, Digest32}
import scorex.util.encode.Base16

object AuthoredEvalAvlReviewRows {
  val OpUpdateDigest = "AvlTree.updateDigest_any_length_v6"
  val OpUntaken      = "AvlTree.unsupported_eval_nodes_untaken_v6"
  val Source = "santa:authored-avl-review-rows"
  val Stamp  = "jvm:sigma-state-6.0.7"
  val Activated: Byte = 3

  // ── inputs: the reference's prover, as the evidence's `RefAvl.java gen` drives it ───────────────────────────────
  private def fill(n: Int, v: Int): Array[Byte] = Array.fill[Byte](n)(v.toByte)
  val K1: String = Base16.encode(fill(32, 1))
  val K2: String = Base16.encode(fill(32, 2))
  val V2: String = "0c"
  /** (D0, Pf): tree {K1 -> 0a0b, K3 -> 0d0e0f}, keys 32 bytes, values unsized; Pf = the proof of a lookup of K1. */
  lazy val (d0: String, pf: String) = {
    val p = new BatchAVLProver[Digest32, Blake2b256.type](keyLength = 32, valueLengthOpt = None)
    p.performOneOperation(Insert(ADKey @@ fill(32, 1), ADValue @@ Base16.decode("0a0b").get)).get
    p.performOneOperation(Insert(ADKey @@ fill(32, 3), ADValue @@ Base16.decode("0d0e0f").get)).get
    p.generateProof()
    val d = Base16.encode(p.digest)
    p.performOneOperation(Lookup(ADKey @@ fill(32, 1))).get
    (d, Base16.encode(p.generateProof()))
  }

  // ── encoding (rows.py) ──────────────────────────────────────────────────────────────────────────────────────────
  def vlq(n0: Long): String = {
    val sb = new StringBuilder; var n = n0
    do { val b = (n & 0x7f).toInt; n >>>= 7; sb.append(f"${b | (if (n != 0) 0x80 else 0)}%02x") } while (n != 0)
    sb.toString
  }
  def zz(n: Long): String = vlq((n << 1) ^ (n >> 63))
  def cbytes(h: String): String = "0e" + vlq(h.length / 2) + h
  def treeData(dig: String): String = dig + "07" + vlq(32) + "00"   // digest raw, flags 7, key length 32, None
  def T: String = "64" + treeData(d0)                                 // AvlTree constant
  val TRUE = "0101"; val FALSE = "0100"
  val SIGMAPROP = "d1"; val EQ = "93"; val IF = "95"; val ISDEF = "e6"
  private def mc(typeId: String, methodId: String, obj: String, args: String*): String =
    "dc" + typeId + methodId + obj + vlq(args.size.toLong) + args.mkString
  private def mcT(typeId: String, methodId: String, obj: String, targs: String, args: String*): String =
    mc(typeId, methodId, obj, args: _*) + targs
  private def prop(typeId: String, methodId: String, obj: String): String = "db" + typeId + methodId + obj
  def upd(t: String, d: String): String = mc("64", "0f", t, cbytes(d))                  // updateDigest
  def digest(t: String): String = prop("64", "01", t)
  def contains(t: String, k: String, p: String): String = mc("64", "09", t, cbytes(k), cbytes(p))
  def updOps(t: String, b: String): String = mc("64", "08", t, "02" + b)
  def entries: String = "0c3c0e0e" + vlq(1) + vlq(32) + K2 + vlq(V2.length / 2) + V2
  def insert(t: String, p: String): String = mc("64", "0c", t, entries, cbytes(p))
  def serialize(x: String): String = mc("6a", "03", "dd", x)
  def deserAvl(b: String): String = mcT("6a", "04", "dd", "64", b)
  def tl(t: String, k: String, p: String): String = "b7" + t + cbytes(k) + cbytes(p)

  /** A tree from a body: version 0 unsized, else size-flagged. */
  def tree(body: String, v: Int): String =
    if (v == 0) "00" + body else f"${0x08 | v}%02x" + vlq(body.length / 2) + body

  val D1: String  = "01"
  val D34: String = "33" * 34

  // CreateAvlTree (#1051's rows): flags 7, a 33-byte digest of 0x11, key length 32, the fourth value an Option[Int]
  val D11: String = "0e21" + "11" * 33
  def cat(vl: String): String = "b6" + "0207" + D11 + "04" + zz(32) + vl
  def catUntaken(vl: String): String = SIGMAPROP + IF + FALSE + EQ + digest(cat(vl)) + D11 + TRUE
  val VlNone  = "2800"       // Option[Int] constant None
  val VlGv    = "e30104"     // getVar[Int](1)
  val VlGvOpt = "e4e30228"   // getVar[Option[Int]](2).get

  // ── rows ────────────────────────────────────────────────────────────────────────────────────────────────────────
  /** `cause`: a refusal row's reason, a prefix of one entry of the throwable's cause chain (`causes`); blessing
    * checks it, so a refusal for some other reason cannot bless silently. */
  case class Row(op: String, name: String, script: String, treeHex: String, ergoTree: Int, reject: Boolean,
                 cause: String = "")

  def causes(t: Throwable): List[String] =
    Iterator.iterate(t)(_.getCause).takeWhile(_ != null).map(c => s"${c.getClass.getSimpleName}(${c.getMessage})").toList

  def rows: Seq[Row] = {
    val u = OpUpdateDigest
    Seq(
      Row(u, "deserializeTo-1byte-errored#0",
        "sigmaProp(deserializeTo[AvlTree](serialize(T.updateDigest(Coll(1)))).digest == Coll(1))  // the reader takes " +
        "33 digest bytes and the 4 bytes run out: errored",
        tree(SIGMAPROP + EQ + digest(deserAvl(serialize(upd(T, D1)))) + cbytes(D1), 3), 3, reject = true,
        cause = "IllegalArgumentException(requirement failed: Not enough bytes in the buffer: 33)"),
      Row(u, "deserializeTo-34byte-false#1",
        "sigmaProp(deserializeTo[AvlTree](serialize(T.updateDigest(34 x 0x33))).digest == d)  // the reader takes a " +
        "33-byte digest, so the tree it returns does not have d as its digest: false (the row checks the digest only)",
        tree(SIGMAPROP + EQ + digest(deserAvl(serialize(upd(T, D34)))) + cbytes(D34), 3), 3, reject = false),
      Row(u, "contains-34byte-false#2",
        "sigmaProp(T.updateDigest(34 x 0x33).contains(K1, Pf) == false)  // no verifier over a 34-byte digest: " +
        "contains is false",
        tree(SIGMAPROP + EQ + contains(upd(T, D34), K1, pf) + FALSE, 3), 3, reject = false),
      Row(u, "insert-1byte-v3-none#3",
        "sigmaProp(T.updateDigest(Coll(1)).insert(Coll((K2, 0c)), Pf).isDefined)  // over T's own digest this insert " +
        "succeeds; over 1 byte it fails, and at tree v3 the failed insert is None, so false",
        tree(SIGMAPROP + ISDEF + insert(upd(T, D1), pf), 3), 3, reject = false),
      Row(u, "insert-1byte-v0-errored#4",
        "sigmaProp(T.updateDigest(Coll(1)).insert(Coll((K2, 0c)), Pf).isDefined)  // the same at tree v0 (unsized): " +
        "below tree v3 the failed insert raises, errored",
        tree(SIGMAPROP + ISDEF + insert(upd(T, D1), pf), 0), 0, reject = true,
        cause = "InterpreterException(Incorrect insert for CAvlTree("),
      Row(u, "updateOperations-1byte-true#5",
        "sigmaProp(T.updateDigest(Coll(1)).updateOperations(0).digest == Coll(1))  // the stored digest is kept",
        tree(SIGMAPROP + EQ + digest(updOps(upd(T, D1), "00")) + cbytes(D1), 3), 3, reject = false),
      Row(OpUntaken, "treelookup-untaken-true#0",
        "sigmaProp(if (false) TreeLookup(T, K1, Pf).isDefined else true)  // TreeLookup parses; in a branch never " +
        "taken it is never evaluated: true",
        tree(SIGMAPROP + IF + FALSE + ISDEF + tl(T, K1, pf) + TRUE, 3), 3, reject = false),
      Row(OpUntaken, "createavltree-none-untaken-true#1",
        "sigmaProp(if (false) CreateAvlTree(7, d, 32, None).digest == d else true)  // four values, the fourth an " +
        "Option[Int] constant; tree v3: true",
        tree(catUntaken(VlNone), 3), 3, reject = false),
      Row(OpUntaken, "createavltree-getvar-untaken-v0-true#2",
        "sigmaProp(if (false) CreateAvlTree(7, d, 32, getVar[Int](1)).digest == d else true)  // the fourth value an " +
        "expression, at tree v0 (unsized): true",
        tree(catUntaken(VlGv), 0), 0, reject = false),
      Row(OpUntaken, "createavltree-getvar-option-untaken-true#3",
        "sigmaProp(if (false) CreateAvlTree(7, d, 32, getVar[Option[Int]](2).get).digest == d else true)  // the " +
        "fourth value a non-constant Option[Int]; tree v3: true",
        tree(catUntaken(VlGvOpt), 3), 3, reject = false))
  }

  private val dummyInput: Json = Json.obj("kind" -> Json.fromString("Int"), "value" -> Json.fromInt(0))

  def extract(): Map[String, Json] = {
    val byOp = rows.groupBy(_.op)
    Seq(OpUpdateDigest, OpUntaken).map { op =>
      val entries = byOp(op).map { r =>
        if (r.reject) {
          require(r.cause.nonEmpty, s"${r.name}: a refusal row names its cause")
          EvalCore.evalAppliedOutcome(r.treeHex, dummyInput, Activated)._2 match {
            case Right(vc) => sys.error(s"${r.name}: must be refused at evaluation, got $vc")
            case Left(t) =>
              val cs = causes(t)
              require(cs.exists(_.startsWith(r.cause)),
                s"${r.name}: refused for another reason (want ${r.cause}): ${cs.mkString(" <- ")}")
          }
          SpecExtract.authoredRejectEntryV(op, r.script, r.treeHex, r.name, dummyInput, Activated, r.ergoTree)
        }
        else
          SpecExtract.authoredEntryV(op, r.script, r.treeHex, r.name, dummyInput, Activated, r.ergoTree)
      }
      op -> SpecExtract.authoredEnvelope(op, entries, Source).mapObject(_.add("blessed_by", Json.fromString(Stamp)))
    }.toMap
  }

  def writeVectors(outDir: java.nio.file.Path): Unit =
    SpecExtract.writeStaging("AuthoredEvalAvlReviewRows", extract(), outDir)
}
