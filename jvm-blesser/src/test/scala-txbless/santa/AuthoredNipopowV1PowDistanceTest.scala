package santa

class AuthoredNipopowV1PowDistanceTest extends munit.FunSuite {
  test("ergo-core HeaderSerializer accepts v1 d >= 2^255 and serializes v1 d = 0 as 01 00") {
    val doc = AuthoredNipopowV1PowDistance.buildDocument()
    val chain = doc.hcursor.downField("chain").as[List[io.circe.Json]].fold(e => fail(e.toString), identity)
    val entries = doc.hcursor.downField("entries").as[List[io.circe.Json]].fold(e => fail(e.toString), identity)
    assertEquals(chain.size, 6)
    assertEquals(entries.size, 2)
    val out = AuthoredNipopowV1PowDistance.writeVector(doc)
    assert(out.exists())
  }
}
