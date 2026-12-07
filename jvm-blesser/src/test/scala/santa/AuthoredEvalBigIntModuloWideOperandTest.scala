package santa

import io.circe.Json

class AuthoredEvalBigIntModuloWideOperandTest extends munit.FunSuite {
  private val B = AuthoredEvalBigIntModuloWideOperand
  private lazy val doc = B.extract()(B.Op)
  private lazy val entries: List[Json] =
    doc.hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)

  test("emits 8 entries: 5 accept and 3 errored") {
    assertEquals(entries.size, 8)
    assertEquals(entries.count(_.hcursor.downField("expected").get[String]("error").toOption.contains("errored")), 3)
    assertEquals(doc.hcursor.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.7"))
  }

  test("wide v0 modulo returns exact mathematical values") {
    val m1 = entries(0).hcursor.downField("expected").downField("value").get[String]("value").toOption
    val m2 = entries(2).hcursor.downField("expected").downField("value").get[String]("value").toOption
    val m3 = entries(4).hcursor.downField("expected").downField("value").get[String]("value").toOption
    assertEquals(m1, Some("1"))
    assertEquals(m2, Some("57896044618658097711785492504343953926634992332820282019728792003956564819967"))
    assertEquals(m3, Some("0"))
  }

  test("write staged vectors") {
    val out = java.nio.file.Paths.get("target", "eval-authored")
    B.writeVectors(out)
    assert(java.nio.file.Files.exists(out.resolve(s"${B.Op}.json")))
  }
}
