package santa

import io.circe.Json

class AuthoredEvalMethodCallTypeVarExplicitArgTest extends munit.FunSuite {
  private val B = AuthoredEvalMethodCallTypeVarExplicitArg
  private lazy val v = B.extract()
  private def entries: List[Json] =
    v(B.Op).hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)
  private def str(e: Json, f: String): String = e.hcursor.get[String](f).toOption.getOrElse(fail(f))
  private def errored(e: Json): Boolean =
    e.hcursor.downField("expected").get[String]("error").toOption.contains("errored")
  private def row(id: String): Json = entries.filter(e => str(e, "script").startsWith(s"[$id]")) match {
    case List(e) => e
    case other   => fail(s"want one row [$id], got ${other.map(str(_, "name"))}")
  }

  test("35 rows: 20 errored, 15 accepted across all 6 explicit-type-arg methods") {
    assertEquals(entries.size, 35)
    assertEquals(entries.count(errored), 20)
    assertEquals(entries.count(!errored(_)), 15)
  }

  test("Global.some[Q](1) and siblings accept via arg unification while unspecialized/non-Global cases error") {
    Seq("S1", "S2", "S3", "S4", "S5", "S7", "S8", "S9").foreach(id => assert(!errored(row(id)), id))
    Seq("S6", "S10").foreach(id => assert(errored(row(id)), id))
  }

  test("other 5 methods and polymorphic SFunc cases reject as expected while dead branches and controls accept") {
    Seq("N1", "N2", "N3", "N4", "D1", "D2", "D3", "D4", "D7", "F1", "F2", "F4", "B1", "B2", "B3", "C1", "C2", "C3")
      .foreach(id => assert(errored(row(id)), id))
    Seq("N5", "N6", "D5", "D6", "F3", "B4", "C4").foreach(id => assert(!errored(row(id)), id))
  }

  test("envelope + write") {
    assertEquals(v(B.Op).hcursor.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.7"))
    val outDir = java.nio.file.Paths.get("target", "eval-authored")
    B.writeVectors(outDir)
    assert(java.nio.file.Files.exists(outDir.resolve(s"${B.Op}.json")))
  }
}
