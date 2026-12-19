//! Local MPEG-DASH MPD XML generator for Android ExoPlayer / Media3 adaptive playback.
//!
//! Produces standards-compliant `isoff-on-demand:2011` static MPD manifests from resolved
//! YouTube adaptive video and audio [`crate::extractor::StreamTrack`] lists.

use std::fmt::Write as _;

use crate::extractor::StreamTrack;

/// Escapes XML special characters for safe embedding in XML text nodes and attribute values.
fn escape_xml(input: &str) -> String {
    let mut escaped = String::with_capacity(input.len() + 16);
    for ch in input.chars() {
        match ch {
            '&' => escaped.push_str("&amp;"),
            '<' => escaped.push_str("&lt;"),
            '>' => escaped.push_str("&gt;"),
            '"' => escaped.push_str("&quot;"),
            '\'' => escaped.push_str("&apos;"),
            _ => escaped.push(ch),
        }
    }
    escaped
}

fn resolve_effective_duration(
    duration_seconds: u64,
    video_streams: &[StreamTrack],
    audio_streams: &[StreamTrack],
) -> u64 {
    if duration_seconds > 0 {
        return duration_seconds;
    }
    video_streams
        .iter()
        .chain(audio_streams.iter())
        .filter_map(|t| t.approx_duration_ms)
        .max()
        .map(|ms| (ms + 500) / 1000)
        .unwrap_or(0)
}

fn write_representation(xml: &mut String, track: &StreamTrack, is_audio: bool) {
    let mime_escaped = escape_xml(&track.mime_type);
    let codecs_escaped = escape_xml(&track.codecs);
    let url_escaped = escape_xml(&track.url);
    let bandwidth = track.bitrate.max(1);

    let _ = write!(
        xml,
        "      <Representation id=\"{}\" mimeType=\"{}\"",
        track.itag, mime_escaped
    );
    if !codecs_escaped.is_empty() {
        let _ = write!(xml, " codecs=\"{codecs_escaped}\"");
    }
    let _ = write!(xml, " bandwidth=\"{bandwidth}\"");

    if !is_audio {
        if let Some(w) = track.width {
            let _ = write!(xml, " width=\"{w}\"");
        }
        if let Some(h) = track.height {
            let _ = write!(xml, " height=\"{h}\"");
        }
        if let Some(fps) = track.fps {
            let _ = write!(xml, " frameRate=\"{fps}\"");
        }
    }
    xml.push_str(">\n");

    if is_audio {
        xml.push_str(
            "        <AudioChannelConfiguration schemeIdUri=\"urn:mpeg:dash:23003:3:audio_channel_configuration:2011\" value=\"2\"/>\n",
        );
    }

    let _ = writeln!(xml, "        <BaseURL>{url_escaped}</BaseURL>");

    match (track.index_range, track.init_range) {
        (Some((idx_start, idx_end)), Some((init_start, init_end))) => {
            let _ = writeln!(
                xml,
                "        <SegmentBase indexRange=\"{idx_start}-{idx_end}\">"
            );
            let _ = writeln!(
                xml,
                "          <Initialization range=\"{init_start}-{init_end}\"/>"
            );
            xml.push_str("        </SegmentBase>\n");
        }
        (Some((idx_start, idx_end)), None) => {
            let _ = writeln!(
                xml,
                "        <SegmentBase indexRange=\"{idx_start}-{idx_end}\"/>"
            );
        }
        (None, Some((init_start, init_end))) => {
            xml.push_str("        <SegmentBase>\n");
            let _ = writeln!(
                xml,
                "          <Initialization range=\"{init_start}-{init_end}\"/>"
            );
            xml.push_str("        </SegmentBase>\n");
        }
        (None, None) => {}
    }

    xml.push_str("      </Representation>\n");
}

/// Generates a valid MPEG-DASH static MPD XML manifest with separate video and audio
/// `<AdaptationSet>` blocks, XML-escaped `<BaseURL>` elements, and byte-range `<SegmentBase>`.
pub fn generate_dash_mpd(
    duration_seconds: u64,
    video_streams: &[StreamTrack],
    audio_streams: &[StreamTrack],
) -> String {
    let effective_duration =
        resolve_effective_duration(duration_seconds, video_streams, audio_streams);

    let mut xml = String::with_capacity(2048);
    xml.push_str("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    let _ = writeln!(
        xml,
        "<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\" type=\"static\" mediaPresentationDuration=\"PT{effective_duration}S\" minBufferTime=\"PT1.5S\">"
    );
    xml.push_str("  <Period id=\"0\" start=\"PT0S\">\n");

    let mut adaptation_id: u32 = 0;

    if !video_streams.is_empty() {
        let _ = writeln!(
            xml,
            "    <AdaptationSet id=\"{adaptation_id}\" contentType=\"video\" subsegmentAlignment=\"true\">"
        );
        for track in video_streams {
            write_representation(&mut xml, track, false);
        }
        xml.push_str("    </AdaptationSet>\n");
        adaptation_id += 1;
    }

    if !audio_streams.is_empty() {
        let _ = writeln!(
            xml,
            "    <AdaptationSet id=\"{adaptation_id}\" contentType=\"audio\" subsegmentAlignment=\"true\">"
        );
        for track in audio_streams {
            write_representation(&mut xml, track, true);
        }
        xml.push_str("    </AdaptationSet>\n");
    }

    xml.push_str("  </Period>\n");
    xml.push_str("</MPD>\n");
    xml
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_video_track() -> StreamTrack {
        StreamTrack {
            itag: 248,
            url: "https://rr1.googlevideo.com/videoplayback?itag=248&mime=video/webm&ratebypass=yes"
                .into(),
            mime_type: "video/webm".into(),
            codecs: "vp9".into(),
            bitrate: 2_500_000,
            width: Some(1920),
            height: Some(1080),
            fps: Some(60),
            content_length: Some(50_000_000),
            audio_quality: None,
            is_audio_only: false,
            is_muxed: false,
            init_range: Some((0, 219)),
            index_range: Some((220, 899)),
            approx_duration_ms: Some(245_000),
        }
    }

    fn sample_audio_track() -> StreamTrack {
        StreamTrack {
            itag: 251,
            url: "https://rr1.googlevideo.com/videoplayback?itag=251&pot=tok<1>&ratebypass=yes"
                .into(),
            mime_type: "audio/webm".into(),
            codecs: "opus".into(),
            bitrate: 160_000,
            width: None,
            height: None,
            fps: None,
            content_length: Some(4_800_000),
            audio_quality: Some("AUDIO_QUALITY_HIGH".into()),
            is_audio_only: true,
            is_muxed: false,
            init_range: Some((0, 271)),
            index_range: Some((272, 680)),
            approx_duration_ms: Some(245_000),
        }
    }

    #[test]
    fn test_generate_dash_mpd_contains_valid_video_and_audio_sets() {
        let mpd = generate_dash_mpd(245, &[sample_video_track()], &[sample_audio_track()]);

        assert!(mpd.starts_with("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"));
        assert!(mpd.contains("xmlns=\"urn:mpeg:dash:schema:mpd:2011\""));
        assert!(mpd.contains("profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\""));
        assert!(mpd.contains("type=\"static\""));
        assert!(mpd.contains("mediaPresentationDuration=\"PT245S\""));

        assert!(mpd.contains("<AdaptationSet id=\"0\" contentType=\"video\""));
        assert!(mpd.contains("<AdaptationSet id=\"1\" contentType=\"audio\""));
        assert!(mpd.contains("width=\"1920\" height=\"1080\" frameRate=\"60\""));

        // Verify XML escaping in BaseURL (& and < and >).
        assert!(mpd.contains("&amp;mime=video/webm&amp;ratebypass=yes"));
        assert!(mpd.contains("&amp;pot=tok&lt;1&gt;&amp;ratebypass=yes"));

        // Verify SegmentBase and Initialization ranges.
        assert!(mpd.contains("<SegmentBase indexRange=\"220-899\">"));
        assert!(mpd.contains("<Initialization range=\"0-219\"/>"));
        assert!(mpd.contains("<SegmentBase indexRange=\"272-680\">"));
        assert!(mpd.contains("<Initialization range=\"0-271\"/>"));
        assert!(mpd.trim_end().ends_with("</MPD>"));
    }

    #[test]
    fn test_generate_dash_mpd_audio_only_background_mode() {
        let mpd = generate_dash_mpd(0, &[], &[sample_audio_track()]);

        assert!(mpd.contains("mediaPresentationDuration=\"PT245S\""));
        assert!(!mpd.contains("contentType=\"video\""));
        assert!(mpd.contains("<AdaptationSet id=\"0\" contentType=\"audio\""));
    }
}
