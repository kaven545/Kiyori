"""办公命令的范围校验、回执和实际输出必须一致。"""

from hashlib import sha256
from pathlib import Path

import pytest

from kiyori_office import engines, protocol
from kiyori_office.ops_pdf import ops
from kiyori_office.readers.pdf_reader import pdf_extract_text


def _pdf(path, count):
    from pypdf import PdfWriter

    writer = PdfWriter()
    for page in range(1, count + 1):
        writer.add_blank_page(width=100 + page, height=200)
    with path.open("wb") as stream:
        writer.write(stream)
    return path


@pytest.mark.parametrize("selection", ["", "  ", ",", " , ", "2,", ",2", "2,,3", "3-2", "0", "4", "1-4"])
def test_empty_selection_rejected_before_rotating_source_or_replacing_target(tmp_path, selection):
    source = _pdf(tmp_path / "source.pdf", 3)
    target = _pdf(tmp_path / "old.pdf", 1)
    before = {path: sha256(path.read_bytes()).digest() for path in (source, target)}
    for destination in (
        {"in_place": True, "output_path": str(source)},
        {"overwrite": True, "output_path": str(target)},
    ):
        result = protocol.run("pdf_rotate", {
            "path": str(source), "angle": 90, "range": selection, **destination,
        })
        assert not result["ok"] and result["error"]["code"] == "E_INPUT_SCHEMA", result
        assert not result.get("artifacts")
        assert {path: sha256(path.read_bytes()).digest() for path in before} == before


@pytest.mark.parametrize("arguments, selected", [({}, [1, 2, 3]), ({"range": "2,2"}, [2])])
def test_empty_selection_omitted_and_explicit_rotation_roundtrip(tmp_path, arguments, selected):
    from pypdf import PdfReader

    source = _pdf(tmp_path / "source.pdf", 3)
    original = source.read_bytes()
    target = tmp_path / "rotated.pdf"
    result = protocol.run("pdf_rotate", {
        "path": str(source), "angle": 90, "output_path": str(target), **arguments,
    })
    assert result["ok"] and result["data"]["pages"] == selected, result
    assert source.read_bytes() == original
    assert result["artifacts"][0]["sha256"] == sha256(target.read_bytes()).hexdigest()
    pages = PdfReader(str(target)).pages
    assert [int(page.mediabox.width) for page in pages] == [101, 102, 103]
    assert [page.rotation for page in pages] == [90 if i in selected else 0 for i in (1, 2, 3)]


def test_empty_selection_cannot_expand_read_or_split_to_all_pages(tmp_path):
    source = _pdf(tmp_path / "source.pdf", 3)
    original = source.read_bytes()
    assert pdf_extract_text(source)["pages"] == [0, 1, 2]
    with pytest.raises(protocol.OfficeError) as rejected:
        pdf_extract_text(source, pages=[])
    assert rejected.value.code == "E_INPUT_SCHEMA"
    for command in ("office_read", "pdf_extract", "pdf_split", "pdf_delete_pages"):
        result = protocol.run(command, {"path": str(source), "range": "1, ,3"})
        assert not result["ok"] and result["error"]["code"] == "E_INPUT_SCHEMA", result
        assert not result.get("artifacts")
    assert source.read_bytes() == original


@pytest.fixture
def rendered_pages(monkeypatch):
    calls = []

    def record(command, output, output_index, **options):
        page = int(command[command.index("-f") + 1])
        assert int(command[command.index("-l") + 1]) == page
        assert options["output_is_prefix"] and str(output) == command[output_index] + ".jpg"
        calls.append(page)
        output.write_bytes(("page %d" % page).encode("ascii"))

    monkeypatch.setattr(ops, "require_binary", lambda name, **kwargs: name)
    monkeypatch.setattr(ops, "require_poppler_data", lambda **kwargs: None)
    monkeypatch.setattr(engines, "run_output_command", record)
    return calls


@pytest.mark.parametrize("arguments, error", [
    ({"range": "2-4", "max_pages": 1}, "E_BUDGET_EXCEEDED"),
    ({"range": "1-9"}, "E_BUDGET_EXCEEDED"),
    ({"range": " "}, "E_INPUT_SCHEMA"),
    ({"range": "2,,4"}, "E_INPUT_SCHEMA"),
    ({"range": "4-2"}, "E_INPUT_SCHEMA"),
    ({"range": "3-14"}, "E_INPUT_SCHEMA"),
])
def test_image_limit_and_empty_selection_reject_before_output(tmp_path, rendered_pages, arguments, error):
    source = _pdf(tmp_path / "source.pdf", 10)
    target = tmp_path / "images"
    result = protocol.run("pdf_to_images", {
        "path": str(source), "output_path": str(target), **arguments,
    })
    assert not result["ok"] and result["error"]["code"] == error, result
    assert rendered_pages == [] and not target.exists() and not result.get("artifacts")


@pytest.mark.parametrize("arguments, selected", [
    ({"range": "2-4", "max_pages": 3}, [2, 3, 4]),
    ({"range": "4, 2-4,2", "max_pages": 3}, [4, 2, 3]),
    ({"max_pages": 2}, [1, 2]),
    ({}, list(range(1, 9))),
    ({"range": "1-9", "max_pages": 9}, list(range(1, 10))),
])
def test_image_limit_applies_to_distinct_pages_before_rendering(tmp_path, rendered_pages, arguments, selected):
    source = _pdf(tmp_path / "source.pdf", 10)
    result = protocol.run("pdf_to_images", {"path": str(source), **arguments})
    assert result["ok"] and result["data"]["pages"] == selected, result
    assert rendered_pages == selected
    assert len(result["artifacts"]) == len(selected)
    for page, item in zip(selected, result["artifacts"]):
        payload = Path(item["path"]).read_bytes()
        assert payload == ("page %d" % page).encode("ascii")
        assert item["sha256"] == sha256(payload).hexdigest()
