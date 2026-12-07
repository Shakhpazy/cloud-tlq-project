
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

ROOT = Path(__file__).resolve().parent.parent
PACKAGE_DIR = ROOT / "build" / "python-package"
ZIP_PATH = ROOT / "build" / "python-lambda.zip"

SOURCE_DIR = ROOT / "python" / "src"
SQL_DIR = ROOT / "sql"


def add_directory(archive, source, archive_prefix):
    for path in sorted(source.rglob("*")):
        if not path.is_file():
            continue

        if "__pycache__" in path.parts or path.suffix in {".pyc", ".pyo"}:
            continue

        relative_path = path.relative_to(source)
        archive_name = (Path(archive_prefix) / relative_path).as_posix()
        archive.write(path, archive_name)


def main():
    if PACKAGE_DIR.exists():
        import shutil
        shutil.rmtree(PACKAGE_DIR)

    PACKAGE_DIR.mkdir(parents=True, exist_ok=True)
    ZIP_PATH.parent.mkdir(parents=True, exist_ok=True)

    with ZipFile(ZIP_PATH, "w", ZIP_DEFLATED) as archive:
        add_directory(archive, SOURCE_DIR / "tlq", "tlq")
        add_directory(archive, SQL_DIR, "sql")

    print(f"Package created: {ZIP_PATH}")
    print("Included Python handlers and shared SQL files.")


if __name__ == "__main__":
    main()
