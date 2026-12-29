package santa

import io.circe.Json

/** Anchors the context-extension downcast vectors: a transaction extension value framed by Downcast (0x7d) or
  * Upcast (0x7e) at the root and one level down, under the node's v6 parse context (3, 3) and the pre-6.0 context
  * (2, 2). extract() re-derives every verdict and every re-serialization through the JVM; this pins each entry's
  * verdict, bytes and version. A failure means sigmastate changed how a spending proof's extension parses or is
  * written back, or the blesser built different bytes. */
class AuthoredWireEvaluatedValuesDowncastTest extends munit.FunSuite {
  import AuthoredWireEvaluatedValuesDowncast._
  private lazy val vectors = extract()
  private lazy val vectorsV5 = extractV5()

  private def entries(op: String): List[Json] =
    vectors(op).hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)
  private def isReject(e: Json): Boolean = e.hcursor.get[String]("error").toOption.contains("errored")
  private def bytesHex(e: Json): String = e.hcursor.get[String]("bytes_hex").toOption.getOrElse(fail("bytes_hex"))
  private def rewritten(e: Json): Option[String] = e.hcursor.get[String]("expected_bytes_hex").toOption
  private def version(e: Json): (Int, Int) = {
    val v = e.hcursor.downField("version")
    (v.get[Int]("activated").toOption.get, v.get[Int]("ergoTree").toOption.get)
  }

  private val V33 = (3, 3)
  private val BoxId = "00a19de1b5fa998df5a48630a611180690abad5270c33f23a79baba2f8840d71" // the spent placeholder box
  private val Output = "c0843d" + "0008d3" + "010000" // value 1000000, SigmaProp(true), height 1, no tokens or registers
  /** The one-input transaction (no proof) whose input 0 has the extension {0: value}, one output. */
  private def extTx(value: String): String = "01" + BoxId + "00" + "01" + "00" + value + "00" + "00" + "01" + Output

  test("extension values: a Downcast or Upcast at the root rejects; one level down it parses and is kept at tree v3") {
    val es = entries(OpExt)
    val want: List[(String, Boolean, Option[String], (Int, Int))] = List(
      ("7d040205", true, None, V33),                          // D1 Downcast(Int(1), Long) at the root
      ("7d7e04020506", true, None, V33),                      // D2 Downcast(Upcast(Int(1), Long), BigInt)
      ("7e7d04020506", true, None, V33),                      // D3 Upcast(Downcast(Int(1), Long), BigInt)
      ("860204027d7e04020506", false, None, V33),             // D4 Tuple(1, D2): the items are not cast at parse
      ("860204027e7d04020506", false, None, V33),             // D5 Tuple(1, D3)
      ("8301057e040205", false, None, V33))                   // D6 Coll[Long](Upcast(Int(1), Long))
    assertEquals(es.map(isReject), want.map(_._2))
    want.zip(es).foreach { case ((v, _, to, ver), e) =>
      assertEquals(bytesHex(e), extTx(v), v)
      assertEquals(rewritten(e), to.map(extTx), v)
      assertEquals(version(e), ver, v)
    }
  }

  test("v5: below tree v3 the strip reaches inside a Downcast and into a collection, but not over a non-Constant") {
    val es = vectorsV5(OpExt).hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)
    val want: List[(String, Boolean, Option[String])] = List(
      ("7d040205", true, None),                                 // D1: the root cast fails at every tree version
      ("7d7e04020506", true, None),                             // D2: parsing never strips
      ("7e7d04020506", true, None),                             // D3
      ("860204027d7e04020506", false, Some("860204027d040206")), // D4: the Upcast of the Constant goes, 7d and 06 stay
      ("860204027e7d04020506", false, None),                    // D5: the operand is a Downcast, so the Upcast stays
      ("8301057e040205", false, Some("8301050402")))            // D6: the strip reaches into the item
    assertEquals(es.map(isReject), want.map(_._2))
    want.zip(es).foreach { case ((v, _, to), e) =>
      assertEquals(bytesHex(e), extTx(v), v)
      assertEquals(rewritten(e), to.map(extTx), v)
      assertEquals(version(e), (2, 2), v)
    }
  }

  test("envelopes: santa-wire/v1, authored source, 6.0.6 blessing, kind matches the op") {
    assertEquals(vectors.keySet, Set(OpExt))
    assertEquals(vectorsV5.keySet, Set(OpExt))
    (vectors.toSeq ++ vectorsV5.toSeq).foreach { case (op, env) =>
      val c = env.hcursor
      assertEquals(c.get[String]("schema").toOption, Some("santa-wire/v1"))
      assertEquals(c.get[String]("blessed_by").toOption, Some("jvm:sigma-state-6.0.6"))
      c.downField("entries").as[List[Json]].getOrElse(Nil).foreach { e =>
        assertEquals(e.hcursor.get[String]("kind").toOption, Some(op.takeWhile(_ != '.')))
        assert(e.hcursor.get[String]("source").toOption.exists(_.startsWith("santa:")))
      }
    }
  }

  test("write staging files") {
    val outDir = java.nio.file.Paths.get("target", "wire-authored")
    writeVectors(outDir)
    vectors.keys.foreach(op => assert(java.nio.file.Files.exists(outDir.resolve(s"$op.json")), s"$op.json not written"))
    val outDirV5 = java.nio.file.Paths.get("target", "wire-authored-v5")
    writeVectorsV5(outDirV5)
    assert(java.nio.file.Files.exists(outDirV5.resolve(s"$OpExt.json")), s"v5 $OpExt.json not written")
  }
}