"""One-time three-way resolution for NG 3.26.122220 only."""
import re
import subprocess
from pathlib import Path

FILES = {
    "app/src/main/java/io/legado/app/help/ai/AiConfig.kt": 1,
    "app/src/main/java/io/legado/app/model/ReadBook.kt": 7,
    "app/src/main/java/io/legado/app/ui/book/read/EffectiveReplacesDialog.kt": 11,
    "app/src/main/java/io/legado/app/ui/book/read/ReadBookActivity.kt": 12,
    "app/src/main/java/io/legado/app/ui/book/read/ReadCatalogDialog.kt": 14,
    "app/src/main/java/io/legado/app/ui/book/read/ReadMenu.kt": 15,
    "app/src/main/java/io/legado/app/ui/book/read/config/ReadContentSettingsDialog.kt": 18,
    "app/src/main/java/io/legado/app/ui/book/toc/TocActivity.kt": 19,
    "app/src/main/java/io/legado/app/ui/book/toc/TocScreen.kt": 20,
    "app/src/main/java/io/legado/app/ui/config/ConfigActivity.kt": 21,
    "app/src/main/java/io/legado/app/ui/config/ReadAloudConfigScreen.kt": 24,
    "app/src/main/java/io/legado/app/ui/design/components/compose/NgDialog.kt": 25,
    "app/src/main/java/io/legado/app/ui/design/components/compose/NgDrawerGlassAlertDialog.kt": 26,
    "app/src/main/java/io/legado/app/ui/main/MainActivity.kt": 29,
    "app/src/main/java/io/legado/app/ui/resource/ResourceCenterActivity.kt": 30,
    "app/src/main/java/io/legado/app/ui/widget/NgActionPopup.kt": 32
}

def resolve(i, source):
    def choose(match):
        ours, _, upstream = match.groups()
        if i in (1, 7, 12, 18, 24, 25, 30):
            return upstream
        if i == 14:
            return "import io.legado.app.ui.book.toc.TxtTocEditorDialog\n" + upstream
        if i == 19:
            return "            TocMenuAction.EditTxtToc -> editingTxtToc = true\n" + upstream
        if i == 20:
            return upstream + "            add(TocMenuAction.EditTxtToc.item(R.string.txt_toc_editor, R.drawable.ic_code))\n"
        if i == 21:
            return "            ConfigTag.AI_CONFIG -> finish()\n            ConfigTag.READ_ALOUD_CONFIG,\n            ConfigTag.MULTI_READ_ALOUD_CONFIG -> replaceFragment<ReadAloudConfigFragment>(configTag)\n"
        if i == 29:
            return "import io.legado.app.ui.design.components.compose.showNgMessageDialog\n"
        if i == 32:
            return ours + upstream
        if i in (11, 15, 26):
            return ours
        raise ValueError(i)

    text, count = re.subn(r"(?ms)^<<<<<<<[^\n]*\n(.*?)^\|{7}[^\n]*\n(.*?)^=======\n(.*?)^>>>>>>>[^\n]*\n", choose, source)
    if count != (2 if i == 1 else 1) or "<<<<<<<" in text:
        raise ValueError(f"Unexpected conflict layout in {i}")
    if i == 7:
        text = text.replace("ContentProcessor.get(book.name, book.origin)", "ContentProcessor.get(book)")
    if i == 11:
        text = text.replace("import androidx.compose.ui.text.style.TextOverflow", "import androidx.compose.foundation.layout.Column\nimport androidx.compose.ui.text.style.TextAlign\nimport androidx.compose.ui.text.font.FontWeight\nimport androidx.compose.ui.text.style.TextOverflow")
    if i == 14:
        text = re.sub(r"(?s)                    chooseRule = \{.*?\n                    \},", "                    chooseRule = { bookTocRuleAction(book)?.invoke() },", text)
    if i == 24:
        text = re.sub(r"(?s)            ReadAloudConfigEntry\(\n                title = stringResource\(R.string.ng_multi_reading\).*?onClick = onOpenMulti,\n            \)\n", "", text)
    seen = set()
    return "".join(line for line in text.splitlines(True) if not line.startswith("import ") or not (line in seen or seen.add(line)))

def apply(conflicts):
    for path in conflicts.splitlines():
        index = FILES[path]
        subprocess.run(["git", "checkout", "--conflict=diff3", "--", path], check=True)
        file = Path(path)
        file.write_text(resolve(index, file.read_text()))
        subprocess.run(["git", "add", "--", path], check=True)
