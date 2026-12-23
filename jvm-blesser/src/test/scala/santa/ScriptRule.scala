package santa

import io.circe.{ACursor, Decoder, Json, JsonObject}

/** Which wire refusals come from a script inside the object, and the files they go to.
  *
  * An implementation that copies scripts as bytes (`"scripts": false`, runner-integration.md §2) cannot refuse an
  * object for one, so it is not graded on a file marked `script_rule`. The marker is per file: an envelope that holds
  * such refusals beside other entries is written as two files.
  *
  * The trace says where the reference stopped, not why. A refusal inside a script counts even if a copy fails there too
  * (an input cut short, a wrong declared size). A refusal after a tree with a wrong declared size does not count,
  * although a copy reads other bytes there; the corpus has none of those. */
object ScriptRule {
  private val Schema = "santa-wire/v1"
  /** What the second file of a split envelope adds to the op. */
  val Suffix = "_script_refusals"

  /** The kinds that can hold a script. An `ErgoTree` is the script itself: an implementation that parses none leaves
    * the kind out of its `kinds`. */
  private val Kinds = Set("Box", "Transaction", "BlockTransactions", "Constant")

  /** HotSpot's default MaxJavaStackTraceDepth: a deeper trace loses its outermost frames. */
  private val TraceLimit = 1024

  /** Whether the reference was reading or writing a tree when it threw. The whole cause chain counts: a refusal is
    * often wrapped, and a `ValidationException` records no trace of its own. */
  def insideScript(refusal: Throwable): Boolean = {
    val traces = Iterator.iterate(refusal)(_.getCause).takeWhile(_ != null).map(_.getStackTrace.toSeq).toList
    traces.flatten.exists(_.getClassName.startsWith("sigma.serialization.ErgoTreeSerializer")) || {
      // "No" takes a complete innermost trace. HotSpot leaves some out unless it runs with
      // -XX:-OmitStackTraceInFastThrow, which build.sbt sets.
      val frames = traces.last.size
      if (frames == 0 || frames >= TraceLimit) sys.error(s"ScriptRule: $frames stack frames cannot classify $refusal")
      false
    }
  }

  /** Whether `entry` is a refusal, and the reference makes it because of a script. Asks the reference again. */
  def isScriptRefusal(entry: Json): Boolean = {
    def get[A: Decoder](at: ACursor => ACursor): A =
      at(entry.hcursor).as[A].fold(e => sys.error(s"ScriptRule: $e"), identity)
    val (name, kind) = (get[String](_.downField("name")), get[String](_.downField("kind")))
    if (!Kinds(kind) || entry.hcursor.downField("error").failed) false
    else {
      if (!WireCanonicalize.supports(kind)) sys.error(s"ScriptRule: $name: $kind needs the SANTA_TX_BLESSER build")
      val bytes = get[String](_.downField("bytes_hex"))
      val activated = get[Byte](_.downField("version").downField("activated"))
      val ergoTree = get[Byte](_.downField("version").downField("ergoTree"))
      val refusal =
        try { WireCanonicalize.canonicalize(kind, bytes, activated, ergoTree); None }
        catch { case t: Throwable => Some(t) }
      insideScript(refusal.getOrElse(sys.error(s"ScriptRule: $name is blessed as a refusal; the reference takes it")))
    }
  }

  /** The files an envelope is written as, by op. A wire envelope whose entries are all script refusals is marked; when
    * only some are, they move to a marked `<op>_script_refusals`. Both files keep the entries' names and order. */
  def files(op: String, envelope: Json): Seq[(String, Json)] =
    if (!envelope.hcursor.get[String]("schema").toOption.contains(Schema)) Seq(op -> envelope)
    else {
      val entries = envelope.hcursor.get[Vector[Json]]("entries").fold(e => sys.error(s"ScriptRule: $op: $e"), identity)
      entries.partition(isScriptRefusal) match {
        case (Vector(), _) => Seq(op -> envelope)
        case (_, Vector()) => Seq(op -> marked(envelope))
        case (refusals, rest) =>
          val split = op + Suffix
          Seq(op -> withEntries(envelope, op, rest), split -> marked(withEntries(envelope, split, refusals)))
      }
    }

  private def withEntries(envelope: Json, op: String, entries: Vector[Json]): Json =
    envelope.mapObject(_.add("op", Json.fromString(op)).add("entries", Json.fromValues(entries)))

  /** The marker goes right before the entries: after `blessed_by`, and after `activation_rule` where there is one. */
  private def marked(envelope: Json): Json = envelope.mapObject(o => JsonObject.fromIterable(o.toList.flatMap {
    case kv @ ("entries", _) => Seq("script_rule" -> Json.True, kv)
    case kv                  => Seq(kv)
  }))
}
