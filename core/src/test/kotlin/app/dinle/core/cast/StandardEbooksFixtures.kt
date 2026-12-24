package app.dinle.core.cast

import app.dinle.core.epub.EpubFixtures

/** Hamlet I.i as Standard Ebooks marks it up: one table per scene, a persona cell and a speech cell per row. */
internal object StandardEbooksFixtures {
    fun page(body: String): String = EpubFixtures.xhtml("Act I", """<section epub:type="chapter z3998:drama">$body</section>""")

    val hamletBody: String = """
        <h2><span epub:type="se:label">Act</span> <span epub:type="z3998:ordinal z3998:roman">I</span></h2>
        <section epub:type="z3998:scene">
        <h3><span epub:type="se:label">Scene</span> <span epub:type="z3998:ordinal z3998:roman">I</span></h3>
        <p>Elsinore. A platform before the castle.</p>
        <table><tbody>
        <tr><td/><td>
            <i epub:type="z3998:stage-direction"><b epub:type="z3998:persona">Francisco</b> at his post. Enter to him <b epub:type="z3998:persona">Bernardo</b>.</i>
        </td></tr>
        <tr><td epub:type="z3998:persona">Bernardo</td><td>Who’s there?</td></tr>
        <tr><td epub:type="z3998:persona">Francisco</td><td>Nay, answer me: stand, and unfold yourself.</td></tr>
        <tr><td epub:type="z3998:persona">Bernardo</td><td>Long live the king!</td></tr>
        <tr><td epub:type="z3998:persona">Francisco</td><td>Bernardo?</td></tr>
        <tr><td epub:type="z3998:persona">Bernardo</td><td>He.</td></tr>
        <tr><td epub:type="se:speaker
            z3998:persona">Francisco</td><td epub:type="z3998:verse"><p>
            <span>For this relief much thanks: ’tis bitter cold,</span>
            <br/>
            <span>And I am sick at heart.</span></p></td></tr>
        <tr><td colspan="2" epub:type="z3998:stage-direction">Enter Horatio and Marcellus.</td></tr>
        <tr><td epub:type="z3998:persona">Horatio</td><td>Friends to this ground.</td></tr>
        <tr><td epub:type="z3998:persona">Marcellus</td><td>And liegemen to the Dane.</td></tr>
        <tr><td epub:type="z3998:persona">Francisco</td><td epub:type="z3998:verse"><p>
            <span>Bernardo has my place.</span>
            <br/>
            <span>Give you good night. <i epub:type="z3998:stage-direction">Exit.</i></span></p></td></tr>
        <tr><td epub:type="z3998:persona">Horatio</td><td><i epub:type="z3998:stage-direction">Aside.</i> A piece of him.</td></tr>
        <tr class="together"><td epub:type="z3998:persona">Marcellus<br/>
            Bernardo</td><td>We do, my lord.</td></tr>
        <tr><td epub:type="z3998:persona">First Clown</td><td epub:type="z3998:verse"><p>I’ll cross it, though it blast me.</p></td></tr>
        <tr><td/><td><p epub:type="z3998:stage-direction">Cock crows.</p></td></tr>
        <tr><td/><td epub:type="z3998:verse"><p>If thou hast any sound, speak to me.</p></td></tr>
        <tr><td epub:type="z3998:persona">All</td><td>Lights, lights!</td></tr>
        </tbody></table>
        </section>
    """
}
