import pathlib
import subprocess
import sys

basics_dir = pathlib.Path(sys.argv[1])
python_exe = sys.executable

timeout_count = 0
success_count = 0
skipped_count = 0

for py_file in sorted(basics_dir.glob("*.py")):
    golden_file = py_file.with_suffix(".golden")

    try:
        result = subprocess.run(
            [python_exe, str(py_file)],
            capture_output=True,          # raw bytes, no newline translation
            timeout=5
        )
    except subprocess.TimeoutExpired:
        print(f"TIMEOUT: {py_file}", file=sys.stderr)
        timeout_count += 1
        continue

    if result.returncode != 0:
        # The reference interpreter itself failed: there is no valid golden output.
        golden_file.unlink(missing_ok=True)   # avoid keeping a stale/empty golden
        print(f"SKIPPED (exit {result.returncode}): {py_file}", file=sys.stderr)
        skipped_count += 1
        continue

    golden_file.write_bytes(result.stdout)
    success_count += 1

print(f"\nGenerated: {success_count}, Skipped (non-zero exit): {skipped_count}, Timed out: {timeout_count}")
