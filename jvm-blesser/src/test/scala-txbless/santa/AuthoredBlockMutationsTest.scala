package santa

/** Bless + verify the block-tier reject arm (mutation classes over 2666).
  *
  * Run under SANTA_TX_BLESSER=1; cwd = jvm-blesser/ (forked test JVM).
  *
  * blessMutation itself fail-louds on accept / wrong-reason / runner-path error,
  * so a green suite means: every class rejects, for its intended reason, through
  * the exact runner path. The tests here assert the EMITTED vector shape (what
  * the validate guard will hold committed files to). */
class AuthoredBlockMutationsTest extends munit.FunSuite {

  /** Run once per suite; lazy so a blessAll failure surfaces as a test error. */
  lazy val blessed: Seq[(String, io.circe.Json)] = AuthoredBlockMutations.blessAll()

  private val Classes = Seq(
    "params-shrink-maxBlockCost", "stateroot-flip", "adproof-tamper",
    "txs-reorder", "pow-solution-flip", "version-gate", "proofless", "extension-tamper")

  /** Per-class donor (the source-string assertion below): version-gate rides the
    * epoch-boundary donor — exBlockVersion fires only at epochStarts. */
  private def donorOf(name: String): String =
    if (name == "version-gate") "epoch-boundary-2560" else "bigint-downcast-2666"

  // ── helpers ───────────────────────────────────────────────────────────────

  private def envelope(name: String): io.circe.Json =
    blessed.find(_._1 == name).map(_._2)
      .getOrElse(fail(s"class '$name' not found in blessed output"))

  private def entry(name: String): io.circe.ACursor = {
    val entries = envelope(name).hcursor.downField("entries").focus
      .flatMap(_.asArray)
      .getOrElse(fail(s"$name: entries missing or not an array"))
    if (entries.isEmpty) fail(s"$name: entries empty")
    entries.head.hcursor
  }

  // ── class-set integrity ───────────────────────────────────────────────────

  test("blessed class set matches spec §7 exactly") {
    assertEquals(blessed.map(_._1), Classes,
      "mutation classes drifted from the committed set (spec §7 ranking, then proofless, extension-tamper)")
  }

  // ── per-class vector shape ────────────────────────────────────────────────

  Classes.foreach { name =>

    test(s"$name: envelope is santa-block/v1 with block:mutation: op") {
      assertEquals(envelope(name).hcursor.get[String]("schema").toOption,
        Some("santa-block/v1"), s"$name: schema field")
      assertEquals(envelope(name).hcursor.get[String]("op").toOption,
        Some(s"block:mutation:$name"), s"$name: op field")
    }

    test(s"$name: reject shape (valid=false, post_digest=null, cost=null, reason set)") {
      val ex = entry(name).downField("expected")
      assertEquals(ex.get[Boolean]("valid").toOption, Some(false), s"$name: valid")
      assertEquals(ex.downField("post_digest").focus.map(_.isNull), Some(true),
        s"$name: post_digest must be null on the reject arm")
      assertEquals(ex.downField("cost").focus.map(_.isNull), Some(true),
        s"$name: cost must be null on the reject arm")
      val reason = ex.get[String]("reason").getOrElse(fail(s"$name: reason missing"))
      assert(reason.nonEmpty, s"$name: reason must be a non-empty string")
    }

    test(s"$name: authored provenance source (santa:mutation:…:over:donor)") {
      val source = entry(name).get[String]("source").getOrElse(fail(s"$name: source missing"))
      assertEquals(source, s"santa:mutation:$name:over:${donorOf(name)}")
    }

    test(s"$name: version carried from donor (activated=3, ergoTree=3)") {
      assertEquals(entry(name).downField("version").get[Int]("activated").toOption,
        Some(3), s"$name: activated must be 3")
      assertEquals(entry(name).downField("version").get[Int]("ergoTree").toOption,
        Some(3), s"$name: ergoTree must be 3")
    }
  }

  // ── the section's bytes (runner-contract-block §2) ───────────────────────

  private def section(name: String): String =
    entry(name).downField("block").get[String]("blockTransactions")
      .getOrElse(fail(s"$name: block.blockTransactions must be the section's hex"))

  test("every class carries the transactions as the section's bytes, framed for its own header") {
    Classes.foreach { name =>
      val bt = BlockSectionBytes.parse(section(name))
      assertEquals(bt.headerId.toString,
        entry(name).downField("block").downField("header").get[String]("id").getOrElse(fail("header.id")),
        s"$name: the section's header id")
    }
  }

  test("txs-reorder holds the donor's transactions with only the first two swapped") {
    val ids = BlockSectionBytes.parse(section("txs-reorder")).txs.map(_.id)
    val donorIds = BlockSectionBytes.parse(section("params-shrink-maxBlockCost")).txs.map(_.id)
    assert(donorIds.size >= 2, "the donor needs two transactions to swap")
    assertEquals(ids, donorIds.updated(0, donorIds(1)).updated(1, donorIds(0)))
  }

  test("extension-tamper holds the donor's extension fields with only the first two swapped") {
    def fields(name: String) = entry(name).downField("block").downField("extension").downField("fields")
      .focus.flatMap(_.asArray).getOrElse(fail(s"$name: extension.fields missing"))
    val donor = fields("params-shrink-maxBlockCost")
    assert(donor.size >= 2 && donor(0) != donor(1), "the donor needs two different fields to swap")
    assertEquals(fields("extension-tamper"), donor.updated(0, donor(1)).updated(1, donor(0)))
    assertEquals(entry("extension-tamper").downField("block").downField("header").focus,
      entry("params-shrink-maxBlockCost").downField("block").downField("header").focus)
  }

  test("proofless removes the ADProofs section: bytes and digest both empty") {
    val ap = entry("proofless").downField("block").downField("adProofs")
    assertEquals(ap.get[String]("proofBytes").toOption, Some(""))
    assertEquals(ap.get[String]("digest").toOption, Some(""))
  }

  // ── summary + vector write + file presence ───────────────────────────────

  test("summary + write staging vectors + file check") {
    val sb = new StringBuilder("\n========== AuthoredBlockMutations blessed classes ==========\n")
    blessed.foreach { case (name, _) =>
      val reason = entry(name).downField("expected").get[String]("reason")
        .toOption.getOrElse("ERROR")
      sb.append(s"  $name\n    reason: ${reason.take(110)}\n")
    }
    sb.append("=============================================================\n")
    println(sb.toString)

    val baseDir = java.nio.file.Paths.get("target")
    AuthoredBlockMutations.writeVectors(blessed, baseDir)

    val outDir = baseDir.resolve("block-mutations")
    Classes.foreach { name =>
      val outFile = outDir.resolve(s"$name.json")
      assert(java.nio.file.Files.exists(outFile), s"$name vector file not written to $outDir")
      val raw = {
        val src = scala.io.Source.fromFile(outFile.toFile)
        try src.mkString finally src.close()
      }
      val parsed = io.circe.parser.parse(raw)
        .fold(e => fail(s"$name staged file is not valid JSON: $e"), identity)
      assertEquals(parsed.hcursor.get[String]("schema").toOption,
        Some("santa-block/v1"), s"$name staged file: schema must be santa-block/v1")
    }
  }
}
