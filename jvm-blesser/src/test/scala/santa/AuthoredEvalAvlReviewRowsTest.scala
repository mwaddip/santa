package santa

/** Anchors the AvlTree review rows: each tree is, byte for byte, the one the evidence's published `rows.py` produces
  * (its row ids are given beside each), and the verdicts are the ones blessed. */
class AuthoredEvalAvlReviewRowsTest extends munit.FunSuite {
  private val B = AuthoredEvalAvlReviewRows
  private lazy val vectors = B.extract()
  private def entries(op: String) = vectors(op).hcursor.downField("entries").as[List[io.circe.Json]].fold(e => fail(e.toString), identity)

  /** (entry name, the evidence row id, its published tree bytes). */
  val Published: Seq[(String, String, String)] = Seq(
    ("deserializeTo-1byte-errored#0", "ud_deser.d1.v3",
      "0b3fd193db6401dc6a04dd01dc6a03dd01dc640f64bf260acffd37c960dd946aacfdcc7fedb94dbf665e5581a4013a72e0cc" +
      "32ea4802072000010e0101640e0101"),
    ("deserializeTo-34byte-false#1", "ud_deser.d34.v3",
      "0b8101d193db6401dc6a04dd01dc6a03dd01dc640f64bf260acffd37c960dd946aacfdcc7fedb94dbf665e5581a4013a72e0" +
      "cc32ea4802072000010e2233333333333333333333333333333333333333333333333333333333333333333333640e223333" +
      "3333333333333333333333333333333333333333333333333333333333333333"),
    ("contains-34byte-false#2", "ud_contains.d34.v3",
      "0b8702d193dc6409dc640f64bf260acffd37c960dd946aacfdcc7fedb94dbf665e5581a4013a72e0cc32ea4802072000010e" +
      "2233333333333333333333333333333333333333333333333333333333333333333333020e20010101010101010101010101" +
      "01010101010101010101010101010101010101010e8d0103e97b407dbcbf58aefc91cec7293c87b2afc236f1fbe52f88a0ec" +
      "95cf3719ab210201010101010101010101010101010101010101010101010101010101010101010303030303030303030303" +
      "030303030303030303030303030303030303030303000000020a0b03735ec187876c0e29b389129e0190b22fb6736f4b8bf0" +
      "7a9db07d67c8f17e2b83000104020100"),
    ("insert-1byte-v3-none#3", "ud_insert.d1.v3",
      "0bea01d1e6dc640cdc640f64bf260acffd37c960dd946aacfdcc7fedb94dbf665e5581a4013a72e0cc32ea4802072000010e" +
      "0101020c3c0e0e01200202020202020202020202020202020202020202020202020202020202020202010c0e8d0103e97b40" +
      "7dbcbf58aefc91cec7293c87b2afc236f1fbe52f88a0ec95cf3719ab21020101010101010101010101010101010101010101" +
      "0101010101010101010101010303030303030303030303030303030303030303030303030303030303030303000000020a0b" +
      "03735ec187876c0e29b389129e0190b22fb6736f4b8bf07a9db07d67c8f17e2b8300010402"),
    ("insert-1byte-v0-errored#4", "ud_insert.d1.v0",
      "00d1e6dc640cdc640f64bf260acffd37c960dd946aacfdcc7fedb94dbf665e5581a4013a72e0cc32ea4802072000010e0101" +
      "020c3c0e0e01200202020202020202020202020202020202020202020202020202020202020202010c0e8d0103e97b407dbc" +
      "bf58aefc91cec7293c87b2afc236f1fbe52f88a0ec95cf3719ab210201010101010101010101010101010101010101010101" +
      "010101010101010101010303030303030303030303030303030303030303030303030303030303030303000000020a0b0373" +
      "5ec187876c0e29b389129e0190b22fb6736f4b8bf07a9db07d67c8f17e2b8300010402"),
    ("updateOperations-1byte-true#5", "ud_ops.d1.v3",
      "0b3ad193db6401dc6408dc640f64bf260acffd37c960dd946aacfdcc7fedb94dbf665e5581a4013a72e0cc32ea4802072000" +
      "010e01010102000e0101"),
    ("treelookup-untaken-true#0", "tl_untaken.v3",
      "0bdf01d1950100e6b764bf260acffd37c960dd946aacfdcc7fedb94dbf665e5581a4013a72e0cc32ea48020720000e200101" +
      "0101010101010101010101010101010101010101010101010101010101010e8d0103e97b407dbcbf58aefc91cec7293c87b2" +
      "afc236f1fbe52f88a0ec95cf3719ab2102010101010101010101010101010101010101010101010101010101010101010103" +
      "03030303030303030303030303030303030303030303030303030303030303000000020a0b03735ec187876c0e29b389129e" +
      "0190b22fb6736f4b8bf07a9db07d67c8f17e2b83000104020101"),
    ("createavltree-none-untaken-true#1", "cat_untaken.none.h0b",
      "0b57d195010093db6401b602070e211111111111111111111111111111111111111111111111111111111111111111110440" +
      "28000e211111111111111111111111111111111111111111111111111111111111111111110101"),
    ("createavltree-getvar-untaken-v0-true#2", "cat_untaken.gv.h00",
      "00d195010093db6401b602070e211111111111111111111111111111111111111111111111111111111111111111110440e3" +
      "01040e211111111111111111111111111111111111111111111111111111111111111111110101"),
    ("createavltree-getvar-option-untaken-true#3", "cat_untaken.gvopt.h0b",
      "0b59d195010093db6401b602070e211111111111111111111111111111111111111111111111111111111111111111110440" +
      "e4e302280e211111111111111111111111111111111111111111111111111111111111111111110101")
  )

  test("10 rows: 6 updateDigest, 4 untaken; the trees are the bytes rows.py produces") {
    assertEquals(B.rows.size, 10)
    assertEquals(B.rows.count(_.op == B.OpUpdateDigest), 6)
    assertEquals(B.rows.count(_.op == B.OpUntaken), 4)
    Published.foreach { case (name, rowId, hex) =>
      val r = B.rows.find(_.name == name).getOrElse(fail(s"missing $name"))
      assertEquals(r.treeHex, hex, s"$name (evidence row $rowId)")
    }
  }

  test("verdicts as blessed") {
    def exp(op: String, n: String) = entries(op).find(_.hcursor.get[String]("name").toOption.contains(n))
      .getOrElse(fail(n)).hcursor.downField("expected")
    def raw(op: String, n: String) = exp(op, n).downField("value").get[String]("raw_hex").toOption
    def err(op: String, n: String) = exp(op, n).get[String]("error").toOption
    val u = B.OpUpdateDigest
    Seq("contains-34byte-false#2", "updateOperations-1byte-true#5").foreach(n => assertEquals(raw(u, n), Some("d3"), n))
    Seq("deserializeTo-34byte-false#1", "insert-1byte-v3-none#3").foreach(n => assertEquals(raw(u, n), Some("d2"), n))
    Seq("deserializeTo-1byte-errored#0", "insert-1byte-v0-errored#4").foreach(n => assertEquals(err(u, n), Some("errored"), n))
    entries(B.OpUntaken).foreach(e => assertEquals(e.hcursor.downField("expected").downField("value").get[String]("raw_hex").toOption,
      Some("d3"), e.noSpaces.take(80)))
  }

  test("versions: activated 3; tree version as the row says") {
    (entries(B.OpUpdateDigest) ++ entries(B.OpUntaken)).foreach { e =>
      val n = e.hcursor.get[String]("name").toOption.get
      val v = e.hcursor.downField("version")
      assertEquals(v.get[Int]("activated").toOption, Some(3), n)
      assertEquals(v.get[Int]("ergoTree").toOption, Some(if (n.contains("-v0-")) 0 else 3), n)
    }
  }

  test("the two refusals fail for the reasons their descriptions give, and not for each other's") {
    val refusals = B.rows.filter(_.reject)
    assert(refusals.map(_.name) == Seq("deserializeTo-1byte-errored#0", "insert-1byte-v0-errored#4"))
    refusals.foreach { r =>
      val cs = EvalCore.evalAppliedOutcome(r.treeHex, io.circe.Json.obj("kind" -> io.circe.Json.fromString("Int"),
        "value" -> io.circe.Json.fromInt(0)), B.Activated)._2.left.toOption.map(B.causes).getOrElse(Nil)
      assert(cs.exists(_.startsWith(r.cause)), s"${r.name}: ${cs.mkString(" <- ")}")
      assert(!cs.exists(_.startsWith(refusals.filterNot(_ == r).head.cause)), s"${r.name}: the other row's cause matches too")
    }
  }

  test("staging") {
    val out = java.nio.file.Paths.get("target/authored-staging")
    B.writeVectors(out)
    Seq(B.OpUpdateDigest, B.OpUntaken).foreach(op => assert(java.nio.file.Files.exists(out.resolve(s"$op.json")), op))
  }
}
