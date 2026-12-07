package santa

import java.nio.file.Paths

import io.circe.Json

/** Bless + lock the context-header-linkage transaction vectors. blessAll() fails loud unless
  * ergo-core 6.0.8 produces each entry's exact verdict, cost, and ErgoLikeContext failure reason. */
class AuthoredTxContextHeaderLinkageTest extends munit.FunSuite {
  import AuthoredTxContextHeaderLinkage._

  private lazy val blessed = blessAll().toMap

  private def entries: List[Json] =
    blessed(Path).hcursor.downField("entries").as[List[Json]].fold(e => fail(s"entries: $e"), identity)

  private def valid(e: Json): Boolean =
    e.hcursor.downField("expected").get[Boolean]("valid").toOption.get

  private def cost(e: Json): Option[Long] =
    e.hcursor.downField("expected").get[Long]("cost").toOption

  private def reason(e: Json): Option[String] =
    e.hcursor.downField("expected").get[String]("reason").toOption

  private def treeVersion(e: Json): Int =
    e.hcursor.downField("version").get[Int]("ergoTree").toOption.get

  private def activatedVersion(e: Json): Int =
    e.hcursor.downField("version").get[Int]("activated").toOption.get

  test("ErgoLikeContext header-chain linkage and v1 d=0 node-vs-sigma parentId mismatch") {
    val es = entries
    assertEquals(es.length, 16)
    assertEquals(
      es.map(valid),
      List(
        true,  // linked-v4-pair-accept
        true,  // empty-headers-genesis-parent-accept
        true,  // v1-d1-head-accept
        true,  // v1-d2p255-wide-head-accept
        false, // broken-header-chain-reversed-reject
        false, // broken-header-chain-skipped-reject
        false, // v1-d0-canonical-node-parent-mismatch-reject
        false, // v1-d0-noncanon-sigma-parent-mismatch-reject
        false, // v1-d0-nonhead-node-link-reject
        true,  // v1-d0-nonhead-sigma-link-accept
        true,  // storage-rent-linked-control-accept
        false, // storage-rent-broken-chain-reject
        false, // storage-rent-v1-d0-parent-mismatch-reject
        true,  // unverified-softfork-linked-control-accept
        false, // unverified-softfork-broken-chain-reject
        false  // unverified-softfork-v1-d0-parent-mismatch-reject
      )
    )

    // Verify exact accept costs across ordinary script, storage-rent, and unverified soft-fork arms.
    List(0, 1, 2, 3, 9).foreach(i => assertEquals(cost(es(i)), Some(12105L), s"entry #$i script cost"))
    assertEquals(cost(es(10)), Some(12150L), "entry #10 storage-rent cost")
    assertEquals(cost(es(13)), Some(12100L), "entry #13 unverified soft-fork cost")

    // Verify version metadata matches the spent box ErgoTree version and voted blockVersion.
    (0 to 12).foreach { i =>
      assertEquals(activatedVersion(es(i)), 3, s"entry #$i activated version")
      assertEquals(treeVersion(es(i)), 0, s"entry #$i ergoTree version")
    }
    (13 to 15).foreach { i =>
      assertEquals(activatedVersion(es(i)), 4, s"entry #$i activated version")
      assertEquals(treeVersion(es(i)), 4, s"entry #$i ergoTree version")
    }

    // Verify exact reject reason split: Incorrect chain vs preHeader.parentId mismatch.
    List(4, 5, 8, 11, 14).foreach { i =>
      assert(reason(es(i)).exists(_.contains("Incorrect chain:")), s"entry #$i reason: ${reason(es(i))}")
    }
    List(6, 7, 12, 15).foreach { i =>
      assert(
        reason(es(i)).exists(_.contains("preHeader.parentId should be id of the best header")),
        s"entry #$i reason: ${reason(es(i))}"
      )
    }
  }

  test("write vectors") {
    writeVectors(blessed.toSeq, Paths.get("..", "vectors"))
  }
}
