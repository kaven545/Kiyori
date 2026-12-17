/** Kiyori 内置音乐能力。引用由宿主生成，不包含脚本、私有链接或解析后的媒体 URL。 */
export interface MusicTrackSummary {
    track_ref: string; platform: string; id: string | null; title: string; artist: string; album: string;
    duration_ms: number; local: boolean;
}
export interface MusicCatalogSummary {
    catalog_ref: string; platform: string; type: 'playlist' | 'album' | 'artist';
    id: string; title: string; subtitle: string;
    author?: string; track_count?: number; play_count?: number;
}
export interface MusicPlayerStatus {
    state: 'stopped' | 'resolving' | 'buffering' | 'playing' | 'paused' | 'suspended' | 'ended' | 'error';
    entry_id: string | null; queue_size: number; queue_index: number | null;
    position_ms: number; duration_ms: number; volume: number;
    repeat: 'off' | 'one' | 'all' | 'shuffle' | 'single'; requested_quality: string | null;
    error: string | null; can_seek: boolean; owns_audio_runtime: boolean;
    can_resume: boolean; can_next: boolean; can_previous: boolean; current_track: MusicTrackSummary | null;
    speed?: number; sleep_timer_remaining_ms?: number; is_favorite?: boolean;
}
export interface MusicRequestInputs {
    capabilities: Record<string, never>;
    search: {
        query: string;
        platform?: 'wy' | 'tx' | 'kg' | 'kw' | 'mg' | 'all';
        type?: 'song' | 'playlist' | 'album' | 'artist';
        page?: number;
    };
    discover: {
        kind: 'charts' | 'chart_tracks' | 'playlists' | 'catalog' | 'hot_search';
        platform?: 'wy' | 'tx' | 'kg' | 'kw' | 'mg' | 'all';
        chart_id?: string;
        catalog_ref?: string;
        category?: string;
        order?: 'hot' | 'new';
        page?: number;
    };
    library: { collection?: 'favorites' | 'history' | 'playlists' | 'playlist'; list_id?: string; offset?: number; limit?: number };
    manage_library: {
        command: 'favorite' | 'unfavorite' | 'create_playlist' | 'rename_playlist' | 'add_to_playlist' | 'remove_from_playlist';
        track_refs?: string[];
        list_id?: string;
        name?: string;
    };
    play: { track_refs: string[]; start_index?: number; expected_entry_id?: string };
    enqueue: { track_refs: string[]; next?: boolean; expected_entry_id?: string };
    lyrics: { track_ref?: string; lyric_ref?: string; kind?: 'original' | 'translation' | 'romanized'; offset?: number; limit?: number };
    comments: { track_ref?: string; sort?: 'hot' | 'latest'; page?: number };
    status: Record<string, never>;
    queue: { offset?: number; limit?: number };
    control: {
        command: 'pause' | 'resume' | 'stop' | 'next' | 'previous' | 'select' | 'remove' | 'move' | 'seek' | 'volume' | 'repeat' | 'speed' | 'sleep_timer';
        entry_id?: string; expected_entry_id?: string; position_ms?: number; volume?: number;
        repeat?: MusicPlayerStatus['repeat']; speed?: number; minutes?: number; to_index?: number;
    };
}
export interface MusicRequestOutputs {
    capabilities: {
        platforms: Array<{ id: string; name: string; actions: string[]; qualities: string[] }>;
        source_enabled: boolean; active_source_name: string | null; preferred_quality: string;
        default_search_platform: string; discovery_platforms: string[]; search_types: string[];
        playback_speed: number; sleep_timer_remaining_ms: number;
        favorites_count: number; playlists_count: number; history_count: number;
        reference_lifetime_minutes: number; reference_capacity: number; setup: string;
    };
    search: {
        query: string; platform: string; type: string; page: number; total: number; next_page: number | null;
        tracks?: MusicTrackSummary[]; entries?: MusicCatalogSummary[];
    };
    discover: Record<string, unknown>;
    library: { offset: number; total: number; next_offset: number | null } &
        ({ tracks: MusicTrackSummary[] } | { lists: Array<{ list_id: string; name: string; track_count: number }> });
    manage_library: { accepted: boolean; command: string; list_id?: string; name?: string; track_count?: number; favorites_count?: number };
    play: { accepted: boolean; playback_confirmed: false; message: string; status: MusicPlayerStatus };
    enqueue: MusicRequestOutputs['play'];
    lyrics: {
        track: MusicTrackSummary; lyric_ref: string; kind: 'original' | 'translation' | 'romanized'; format: 'lrc' | 'text';
        available: boolean; text: string; offset: number; total_chars: number; next_offset: number | null; complete: boolean;
    };
    comments: {
        track: MusicTrackSummary; sort: 'hot' | 'latest'; page: number; total: number;
        comments: Array<{ user: string; text: string; time: string; likes: number }>;
    };
    status: MusicPlayerStatus;
    queue: {
        items: Array<{ entry_id: string; index: number; title: string; artist: string; current: boolean; track?: MusicTrackSummary }>;
        offset: number; total: number; next_offset: number | null; status: MusicPlayerStatus;
    };
    control: { accepted: boolean; status: MusicPlayerStatus };
}
