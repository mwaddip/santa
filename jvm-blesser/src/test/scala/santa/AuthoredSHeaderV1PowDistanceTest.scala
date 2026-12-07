package santa

import io.circe.Json

class AuthoredSHeaderV1PowDistanceTest extends munit.FunSuite {
  private val B = AuthoredSHeaderV1PowDistance
  private lazy val wire = B.extractWire()
  private lazy val eval = B.extractEval()

  private def entries(doc: Json): List[Json] =
    doc.hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)

  test("wire Constant and ErgoTree each emit 7 entries: 3 identity, 2 non-identity, 2 errored") {
    for (op <- Seq(B.OpConstant, B.OpErgoTree)) {
      val es = entries(wire(op))
      assertEquals(es.size, 7, op)
      assertEquals(es.count(_.hcursor.get[String]("error").toOption.contains("errored")), 2, op)
      assertEquals(es.count(_.hcursor.get[String]("expected_bytes_hex").isRight), 2, op)
      assertEquals(wire(op).hcursor.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.7"))
    }
  }

  test("eval Global.deserializeTo[Header] emits 7 entries: 5 accept, 2 errored") {
    val es = entries(eval(B.OpEval))
    assertEquals(es.size, 7)
    assertEquals(es.count(_.hcursor.downField("expected").get[String]("error").toOption.contains("errored")), 2)
    assertEquals(eval(B.OpEval).hcursor.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.7"))
  }

  test("write staged vectors") {
    val wireOut = java.nio.file.Paths.get("target", "wire-authored")
    val evalOut = java.nio.file.Paths.get("target", "eval-authored")
    B.writeVectors(wireOut, evalOut)
    assert(java.nio.file.Files.exists(wireOut.resolve(s"${B.OpConstant}.json")))
    assert(java.nio.file.Files.exists(wireOut.resolve(s"${B.OpErgoTree}.json")))
    assert(java.nio.file.Files.exists(evalOut.resolve(s"${B.OpEval}.json")))
  }
}
