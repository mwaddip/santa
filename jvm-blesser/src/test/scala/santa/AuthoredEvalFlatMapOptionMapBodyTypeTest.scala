package santa

import io.circe.Json

class AuthoredEvalFlatMapOptionMapBodyTypeTest extends munit.FunSuite {
  private val B = AuthoredEvalFlatMapOptionMapBodyType
  private lazy val doc = B.extract()(B.Op)
  private lazy val entries: List[Json] =
    doc.hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)

  test("emits 15 entries: 8 accept and 7 errored") {
    assertEquals(entries.size, 15)
    assertEquals(entries.count(_.hcursor.downField("expected").get[String]("error").toOption.contains("errored")), 7)
    assertEquals(doc.hcursor.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.7"))
  }

  test("write staged vectors") {
    val out = java.nio.file.Paths.get("target", "eval-authored")
    B.writeVectors(out)
    assert(java.nio.file.Files.exists(out.resolve(s"${B.Op}.json")))
  }
}
