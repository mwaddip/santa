package santa

import io.circe.Json

/** Anchors the `Global.serialize_runtime_class_empty_wrong_elem` family. Five rows:
  * A (Coll[Byte] static / Coll[Int] runtime, empty) and B (Coll[Boolean] static / Coll[Int]
  * runtime, empty) reject because the JVM casts the backing array regardless of item count;
  * C (non-empty wrong-class) is the non-empty control; D and E (Coll[Int] static / empty
  * Coll[Long] or Coll[Byte] runtime) accept because CoreDataSerializer only casts SByte/SBoolean
  * backing arrays. */
class AuthoredEvalSerializeRuntimeClassEmptyWrongElemTest extends munit.FunSuite {
  private val B = AuthoredEvalSerializeRuntimeClassEmptyWrongElem
  private lazy val v = B.extract()
  private def entries: List[Json] = v(B.Op)
    .hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)
  private def str(e: Json, f: String): String = e.hcursor.get[String](f).toOption.getOrElse(fail(f))
  private def errored(e: Json): Boolean =
    e.hcursor.downField("expected").get[String]("error").toOption.contains("errored")
  private def row(id: String): Json = entries.filter(e => str(e, "script").startsWith(s"[$id]")) match {
    case List(e) => e
    case other   => fail(s"want one row [$id], got ${other.map(str(_, "name"))}")
  }

  test("5 rows: 3 errored (A B C) and 2 accepting controls (D E)") {
    assertEquals(entries.size, 5)
    assertEquals(entries.count(errored), 3)
    Seq("A", "B", "C").foreach(id => assert(errored(row(id)), id))
    Seq("D", "E").foreach(id => assert(!errored(row(id)), id))
  }

  test("A and B: empty wrong-class collections under Coll[Byte]/Coll[Boolean] are refused by JVM") {
    assert(errored(row("A")), "A: Coll[Byte] static / Coll[Int] runtime (empty) is errored")
    assert(errored(row("B")), "B: Coll[Boolean] static / Coll[Int] runtime (empty) is errored")
    assert(str(row("A"), "script").contains("SEPARATING: empty wrong-class collection"),
      "A must say it separates on empty wrong-class")
    assert(str(row("B"), "script").contains("SEPARATING: empty wrong-class collection"),
      "B must say it separates on empty wrong-class")
  }

  test("C: non-empty wrong-class control") {
    assert(errored(row("C")), "C: non-empty wrong-class is errored")
    assert(str(row("C"), "script").contains("CONTROL"),
      "C must be labeled as the non-empty control")
  }

  test("every errored row says it SEPARATES or is CONTROL") {
    entries.foreach { e =>
      val d = str(e, "script")
      assert(d.contains("SEPARATING") || d.contains("CONTROL"),
        s"${str(e, "name")}: $d must say SEPARATING or CONTROL")
    }
  }

  test("envelope + write") {
    assertEquals(v(B.Op).hcursor.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.7"))
    val outDir = java.nio.file.Paths.get("target", "eval-authored")
    B.writeVectors(outDir)
    assert(java.nio.file.Files.exists(outDir.resolve(s"${B.Op}.json")))
  }
}
