import hashlib
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import threading
import time


def verify(java, jar, trial, stage):
    events = []
    with (trial / f'{stage}.log').open('x') as log, subprocess.Popen(
        [java, '-Xms1G', '-Xmx2G', '-XX:ActiveProcessorCount=4', '-jar', jar, 'nogui'],
        cwd=trial, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        user='nobody', group='nogroup', extra_groups=[], text=True, errors='replace',
    ) as server:
        def drain():
            for line in server.stdout:
                events.append(line)
                log.write(line)
                log.flush()

        def wait(marker, offset=0):
            deadline = time.monotonic() + 180
            while server.poll() is None and time.monotonic() < deadline:
                if any(marker in line for line in events[offset:]):
                    return
                time.sleep(0.1)
            raise RuntimeError(f'{trial} {stage}: missing {marker}')

        def send(command):
            server.stdin.write(command + '\n')
            server.stdin.flush()

        reader = threading.Thread(target=drain)
        reader.start()
        try:
            wait('Done (')
            if stage == 'generate':
                send('forceload add 8192 8192 8208 8192')
            for coord, block in ((8192, 'emerald_block'), (8208, 'gold_block')):
                offset = len(events)
                deadline = time.monotonic() + 45
                marker = f'M46_GENERATOR_{coord}'
                while time.monotonic() < deadline and server.poll() is None:
                    send(f'execute if block {coord} 65 8192 minecraft:{block} run say {marker}')
                    time.sleep(0.5)
                    if any(marker in line for line in events[offset:]):
                        break
                else:
                    raise RuntimeError(f'{trial} {stage}: missing {block} at {coord}')
            offset = len(events)
            send('save-all flush')
            wait('Saved the game', offset)
            send('stop')
            if server.wait(timeout=120):
                raise RuntimeError(f'{trial} {stage}: server exit {server.returncode}')
        finally:
            if server.poll() is None:
                try:
                    send('stop')
                    server.wait(timeout=60)
                except (BrokenPipeError, subprocess.TimeoutExpired):
                    server.kill()
                    server.wait()
            reader.join()
    if any('Failed to save chunk' in line for line in events):
        raise RuntimeError(f'{trial} {stage}: chunk-save error')
    print(trial.name, stage, 'passed', flush=True)


def main():
    java, upstream, candidate, template, fixture = map(lambda arg: Path(arg).resolve(), sys.argv[1:])
    root = Path(tempfile.mkdtemp(prefix='accellium-m46-generator-', dir='/var/tmp'))
    root.chmod(0o755)
    print(root, flush=True)
    for label, jar in (('arclight', upstream), ('accellium', candidate)):
        trial = root / label
        trial.mkdir()
        for name in ('eula.txt', 'mods', 'libraries'):
            source = template / name
            if source.is_dir():
                shutil.copytree(source, trial / name)
            else:
                shutil.copyfile(source, trial / name)
        (trial / 'plugins').mkdir()
        shutil.copyfile(fixture, trial / 'plugins/fixture.jar')
        (trial / 'bukkit.yml').write_text('worlds:\n  world:\n    generator: M46GeneratorFixture\n')
        (trial / 'server.properties').write_text(
            'server-ip=127.0.0.1\nserver-port=49208\nlevel-name=world\nlevel-seed=314159\n'
            'view-distance=3\nsimulation-distance=3\nonline-mode=true\nwhite-list=true\n'
        )
        for path in (trial, *trial.rglob('*')):
            shutil.chown(path, user='nobody', group='nogroup')
        with jar.open('rb') as binary:
            (trial / 'digest.txt').write_text(hashlib.file_digest(binary, 'sha256').hexdigest() + '\n')
        verify(java, jar, trial, 'generate')
        verify(java, jar, trial, 'reopen')


if __name__ == '__main__':
    main()
