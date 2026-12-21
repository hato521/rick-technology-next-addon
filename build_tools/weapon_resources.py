"""Linked to build.py and weapon_assets.lock.json: verify the bundled beta3 presentation assets.
This checks archive contents and resource references, not a GL/audio game session.
"""
import hashlib
import json
import struct


def verify_public_voices(assets, sounds):
    """The public catalog uses a single silent clip for 86 resident and 11 Prime events."""
    resident = [key for key in sounds if key.startswith('citadel.rick.')]
    prime = [key for key in sounds if key.startswith('prime_')]
    assert len(resident) == 86 and len(prime) == 11, 'Incomplete public voice catalog'
    for key in resident + prime:
        clips = sounds[key]['sounds']
        assert len(clips) == 1 and clips[0]['name'] == 'rick_technology_addon:voice_silence', key
    silent = (assets / 'sounds/voice_silence.ogg').read_bytes()
    assert silent.startswith(b'OggS') and b'\x01vorbis' in silent, 'Invalid silent voice placeholder'


def verify(root):
    resources = root / 'src/main/resources'
    assets = resources / 'assets/rick_technology_addon'
    locked = json.loads((root / 'build_tools/weapon_assets.lock.json').read_text(encoding='utf-8'))
    assert len(locked) >= 50, 'Incomplete weapon asset manifest'
    for name, expected in locked.items():
        path = resources / name
        assert path.is_file(), f'Missing weapon asset: {name}'
        data = path.read_bytes()
        assert hashlib.sha256(data).hexdigest() == expected, f'Weapon asset changed without audit: {name}'
        if path.suffix == '.json':
            json.loads(data)
        elif path.suffix == '.png':
            assert data.startswith(b'\x89PNG\r\n\x1a\n'), name
        elif path.suffix == '.ogg':
            assert data.startswith(b'OggS') and b'\x01vorbis' in data, name

    def reference(name, directory, suffix):
        namespace, name = name.split(':', 1)
        if namespace == 'minecraft':
            assert directory == 'textures/particle' and name in {f'generic_{i}' for i in range(8)}, name
            return  # The M79 cloud manifest intentionally uses the vanilla particle atlas.
        assert namespace == 'rick_technology_addon', f'Unexpected external asset: {namespace}:{name}'
        path = assets / directory / (name + suffix)
        assert path.is_file(), f'Unresolved resource: {path}'
        return path

    sounds = json.loads((assets / 'sounds.json').read_text(encoding='utf-8'))
    verify_public_voices(assets, sounds)
    ids = [f'{mode}_fire_{layer}' for mode in ('single', 'blast') for layer in ('1p', '3p', 'far', 'veryfar')]
    ids += ['grenade_explosion_' + layer for layer in ('close', 'far', 'veryfar')]
    for sound_id in ids:
        entries = sounds[sound_id]['sounds']
        assert len(entries) == 1
        reference(entries[0], 'sounds', '.ogg')
    assert sounds['portal_failure']['sounds'] == ['rick_technology_addon:portal_failure_mono']
    failure = reference(sounds['portal_failure']['sounds'][0], 'sounds', '.ogg').read_bytes()
    original = (assets / 'sounds/portal_failure.ogg').read_bytes()
    def audio_info(data):
        identification=data.index(b'\x01vorbis')
        channels=data[identification+11]
        rate=struct.unpack_from('<I',data,identification+12)[0]
        position=0; samples=0
        while position<len(data):
            assert data[position:position+4]==b'OggS', 'Invalid Ogg page'
            granule=struct.unpack_from('<Q',data,position+6)[0]
            if granule!=0xffffffffffffffff:samples=max(samples,granule)
            segments=data[position+26]
            position+=27+segments+sum(data[position+27:position+27+segments])
        assert position==len(data)
        return channels,rate,samples
    assert audio_info(original)==(2,44100,101376), 'Original failure clip must remain intact'
    assert audio_info(failure)==(1,44100,101376), 'Spatial failure clip must preserve every sample frame'
    particle_textures = set()
    for path in (assets / 'particles').glob('*.json'):
        for texture in json.loads(path.read_text())['textures']:
            reference(texture, 'textures/particle', '.png')
            particle_textures.add(texture)
    assert len([name for name in particle_textures if name.startswith('rick_technology_addon:')]) == 20
    assert len([name for name in particle_textures if name.startswith('minecraft:')]) in (0, 8)
    shaders = list((assets / 'shaders/core').glob('*.json'))
    assert {p.stem for p in shaders} == {'rendertype_particle_soft', 'phase_actor'}
    for path in shaders:
        shader = json.loads(path.read_text())
        reference(shader['vertex'], 'shaders/core', '.vsh')
        reference(shader['fragment'], 'shaders/core', '.fsh')
    return f'PASS weapon resources: {len(locked)} hash-pinned assets/licenses, 11 weapon Vorbis sounds plus complete mono failure clip (44100 Hz / 101376 frames), {len(particle_textures)} resolved particle texture references, scoped shader stages; geometry/animation verified separately, no GPU/audio playback claimed'
