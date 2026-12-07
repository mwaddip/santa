package santa

import io.circe.Json

class AuthoredEvalNumericOwnerTypeSpecializationTest extends munit.FunSuite {
  private val B = AuthoredEvalNumericOwnerTypeSpecialization
  private lazy val v = B.extract()
  private def entries: List[Json] =
    v(B.Op).hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)
  private def errored(e: Json): Boolean =
    e.hcursor.downField("expected").get[String]("error").toOption.contains("errored")

  test("16 rows: 8 accepted, 8 errored") {
    assertEquals(entries.size, 16)
    assertEquals(entries.count(!errored(_)), 8)
    assertEquals(entries.count(errored), 8)
  }

  test("envelope + write") {
    assertEquals(v(B.Op).hcursor.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.7"))
    val outDir = java.nio.file.Paths.get("target", "eval-authored")
    B.writeVectors(outDir)
    assert(java.nio.file.Files.exists(outDir.resolve(s"${B.Op}.json")))
  }
}
