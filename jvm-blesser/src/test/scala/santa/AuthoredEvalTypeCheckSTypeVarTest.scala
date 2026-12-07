package santa

import io.circe.Json

class AuthoredEvalTypeCheckSTypeVarTest extends munit.FunSuite {
  private val B = AuthoredEvalTypeCheckSTypeVar
  private lazy val doc = B.extract()(B.Op)
  private lazy val entries: List[Json] =
    doc.hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)

  test("emits 12 entries: 6 accept and 6 errored") {
    assertEquals(entries.size, 12)
    assertEquals(entries.count(_.hcursor.downField("expected").get[String]("error").toOption.contains("errored")), 6)
    assertEquals(doc.hcursor.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.7"))
  }

  test("raw OptionGet(optMapR) and taken falseBranch accept Int(1) while all 6 checkType sites reject") {
    val t1Val = entries(0).hcursor.downField("expected").downField("value").get[Int]("value").toOption
    val t5Val = entries(4).hcursor.downField("expected").downField("value").get[Int]("value").toOption
    assertEquals(t1Val, Some(1))
    assertEquals(t5Val, Some(1))
    for (idx <- Seq(1, 2, 3, 9, 10, 11)) {
      assertEquals(
        entries(idx).hcursor.downField("expected").get[String]("error").toOption,
        Some("errored"),
        s"entry #$idx should error"
      )
    }
  }

  test("write staged vectors") {
    val out = java.nio.file.Paths.get("target", "eval-authored")
    B.writeVectors(out)
    assert(java.nio.file.Files.exists(out.resolve(s"${B.Op}.json")))
  }
}
