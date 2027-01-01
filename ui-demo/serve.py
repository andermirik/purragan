"""Add /demo to the existing local v33 simulator. No vehicle transport."""
import argparse
from pathlib import Path
import sys

DEMO = Path(__file__).with_name("Purragan.html")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("voice_qa", type=Path, help="Local voice-qa directory with stand16 and v33 models")
    args = parser.parse_args()
    stand = args.voice_qa.resolve() / "stand16"
    if not (stand / "current.py").is_file() or not DEMO.is_file():
        parser.error("Нужны voice-qa/stand16/current.py и собранный Purragan.html")
    sys.path.insert(0, str(stand))
    from current import ActiveBench
    from stand import Handler, Stand

    class DemoHandler(Handler):
        def get(self, route):
            if route != "/demo":
                return super().get(route)
            # The bundled document supplies its own CSP. Keep the original
            # handler, origin checks, API and asset policy for all other paths.
            data = DEMO.read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Security-Policy", "frame-ancestors 'none'; object-src 'none'")
            self.send_header("Cross-Origin-Resource-Policy", "same-origin")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(data)

    with Stand(("127.0.0.1", 8778), DemoHandler) as server:
        server.bench = ActiveBench(sunroof=False)
        print("Purragan · http://127.0.0.1:8778/demo", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
