#!/usr/bin/env python3
import os, re, subprocess, sys, tempfile, urllib.request, zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "tools/desktop/src/main/composeResources/files/licenses"
CACHE = Path.home() / ".gradle/caches/modules-2/files-2.1"
REPOS = ["https://repo1.maven.org/maven2", "https://dl.google.com/dl/android/maven2"]
APACHE = "Apache-2.0"
CHOICE_OF_APACHE = {"net.java.dev.jna:jna"}

INIT = """
if (gradle.parent == null) gradle.rootProject {
  project(":tools:desktop") {
    tasks.register("listLibraries") {
      doLast {
        val c = configurations.getByName("runtimeClasspath")
        val files = c.incoming.artifactView { isLenient = true }.artifacts.associate { it.id.componentIdentifier to it.file }
        for ((id, file) in files) if (id is org.gradle.api.artifacts.component.ModuleComponentIdentifier) println("LIB ${id.group}:${id.module}:${id.version}\\t$file")
      }
    }
  }
}
"""


def fetch(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "license-list"}), timeout=30) as r:
        return r.read().decode("utf-8", "replace")


def pom_license(g, a, v):
    if f"{g}:{a}" in CHOICE_OF_APACHE:
        return APACHE
    poms = list((CACHE / g / a / v).glob("*/*.pom"))
    text = poms[0].read_text("utf-8") if poms else ""
    for repo in REPOS if not text else []:
        try:
            text = fetch(f"{repo}/{g.replace('.', '/')}/{a}/{v}/{a}-{v}.pom")
            break
        except OSError:
            pass
    if not text:
        return None
    names = [n.text.strip() for n in ET.fromstring(text).findall("{*}licenses/{*}license/{*}name") if n.text]
    return APACHE if names and all(re.search("apache", n, re.I) for n in names) else " / ".join(names) or None


def libraries():
    with tempfile.NamedTemporaryFile("w", suffix=".init.gradle.kts") as f:
        f.write(INIT)
        f.flush()
        r = subprocess.run([ROOT / "gradlew", "-q", "-I", f.name, ":tools:desktop:listLibraries"], cwd=ROOT, text=True, capture_output=True)
    if r.returncode:
        sys.exit(r.stderr)
    return [l[4:].split("\t") for l in r.stdout.splitlines() if l.startswith("LIB ")]


def notice(file):
    if not file.endswith(".jar"):
        return ""
    with zipfile.ZipFile(file) as z:
        found = [z.read(n).decode("utf-8", "replace").strip() for n in z.namelist() if re.fullmatch(r"(META-INF/)?NOTICE(\.txt|\.md)?", n, re.I)]
    return "\n\n".join(found)


def java_home():
    home = os.environ.get("JAVA_HOME")
    if home:
        return Path(home)
    r = subprocess.run(["java", "-XshowSettings:properties", "-version"], text=True, capture_output=True, check=True)
    return Path(re.search(r"java\.home = (.+)", r.stderr)[1].strip())


groups, problems = {}, []
for coordinates, file in libraries():
    g, a, v = coordinates.split(":")
    license = pom_license(g, a, v)
    if license != APACHE:
        problems.append(f"{coordinates}: {license}")
    if notice(file):
        problems.append(f"{coordinates} has a NOTICE file")
    groups.setdefault((g, v), []).append(re.sub("-(desktop|jvm)$", "", a))
if problems:
    sys.exit("Add these by hand first:\n" + "\n".join(problems))

legal = java_home() / "legal/java.base"
texts = {
    "apache-2.0": fetch("https://www.apache.org/licenses/LICENSE-2.0.txt"),
    "peephole": (ROOT / "LICENSE").read_text(),
    "skia": fetch("https://raw.githubusercontent.com/google/skia/main/LICENSE"),
    "openjdk": "\n\n".join((legal / n).read_text("utf-8").strip() for n in ("LICENSE", "ASSEMBLY_EXCEPTION")),
}
rows = [
    ("Google Sans Flex", "", "OFL-1.1", "google-sans-flex", "The app's font"),
    ("OpenJDK", "", "GPL-2.0 with Classpath Exception", "openjdk", "The Java runtime inside the packaged app"),
    ("Skia", "", "BSD-3-Clause", "skia", "Draws the app"),
    ("Libraries inside Skia", "", "Various", "skia-third-party", "HarfBuzz, ICU, libpng and others"),
]
for (g, v), modules in groups.items():
    rows.append((g if len(modules) > 1 else f"{g}:{modules[0]}", v, APACHE, "apache-2.0", ", ".join(sorted(modules)) if len(modules) > 1 else ""))
rows.sort(key=lambda r: r[0].lower())
rows.insert(0, ("Peephole", "", "MIT", "peephole", "This app"))

OUT.mkdir(parents=True, exist_ok=True)
for name, text in texts.items():
    (OUT / f"{name}.txt").write_text(text.replace("\r\n", "\n").strip("\n") + "\n")
missing = {r[3] for r in rows} - {f.stem for f in OUT.glob("*.txt")}
if missing:
    sys.exit(f"No text for {', '.join(sorted(missing))} in {OUT}")
(OUT / "index.tsv").write_text("".join("\t".join(r) + "\n" for r in rows))
print(f"{len(rows)} entries")
