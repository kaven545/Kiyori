/** Kiyori 内置音乐能力。引用由宿主生成，不包含脚本、私有链接或解析后的媒体 URL。 */
export interface MusicTrackSummary {
    track_ref: string; platform: string; id: string | null; title: string; artist: string; album: string;
    duration_ms: number; local: boolean;
}
export interface MusicPlayerStatus {
    state: 'stopped' | 'resolving' | 'buffering' | 'playing' | 'paused' | 'suspended' | 'ended' | 'error';
    entry_id: string | null; queue_size: number; queue_index: number | null;
    position_ms: number; duration_ms: number; volume: number;
    repeat: 'off' | 'one' | 'all' | 'shuffle' | 'single'; requested_quality: string | null;
    error: string | null; can_seek: boolean; owns_audio_runtime: boolean;
    can_resume: boolean; can_next: boolean; can_previous: boolean; current_track: MusicTrackSummary | null;
}
export interface MusicRequestInputs {
    capabilities: Record<string, never>;
    search: { query: string; platform?: 'wy' | 'tx' | 'kg' | 'kw' | 'mg'; page?: number };
    library: { collection?: 'favorites' | 'history' | 'playlists' | 'playlist'; list_id?: string; offset?: number; limit?: number };
    play: { track_refs: string[]; start_index?: number; expected_entry_id?: string };
    enqueue: { track_refs: string[]; next?: boolean; expected_entry_id?: string };
    lyrics: { track_ref?: string; lyric_ref?: string; kind?: 'original' | 'translation'; offset?: number; limit?: number };
    status: Record<string, never>;
    queue: { offset?: number; limit?: number };
    control: { command: 'pause' | 'resume' | 'stop' | 'next' | 'previous' | 'select' | 'remove' | 'seek' | 'volume' | 'repeat';
        entry_id?: string; expected_entry_id?: string; position_ms?: number; volume?: number; repeat?: MusicPlayerStatus['repeat'] };
}
export interface MusicRequestOutputs {
    capabilities: { platforms: Array<{ id: string; name: string; actions: string[]; qualities: string[] }>;
        source_enabled: boolean; preferred_quality: string; reference_lifetime_minutes: number; reference_capacity: number; setup: string };
    search: { query: string; platform: string; page: number; total: number; next_page: number | null; tracks: MusicTrackSummary[] };
    library: { offset: number; total: number; next_offset: number | null } &
        ({ tracks: MusicTrackSummary[] } | { lists: Array<{ list_id: string; name: string; track_count: number }> });
    play: { accepted: boolean; playback_confirmed: false; message: string; status: MusicPlayerStatus };
    enqueue: MusicRequestOutputs['play'];
    lyrics: { track: MusicTrackSummary; lyric_ref: string; kind: 'original' | 'translation'; format: 'lrc' | 'text';
        available: boolean; text: string; offset: number; total_chars: number; next_offset: number | null; complete: boolean };
    status: MusicPlayerStatus;
    queue: { items: Array<{ entry_id: string; index: number; title: string; artist: string; current: boolean; track?: MusicTrackSummary }>;
        offset: number; total: number; next_offset: number | null; status: MusicPlayerStatus };
    control: { accepted: boolean; status: MusicPlayerStatus };
}
