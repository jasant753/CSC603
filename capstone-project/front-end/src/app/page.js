
'use client';

import { useEffect, useState, useRef } from 'react';

export default function DashboardPage() {
  const [story, setStory] = useState(
    'Click New Adventure to begin your journey.'
  );
  const [action, setAction] = useState('');
  const [loading, setLoading] = useState(false);
  const [sessionId, setSessionId] = useState(null);
  const [adventure, setAdventure] = useState(null);

  // Story progress: ACTIVE, WON, or LOST, plus the current chapter.
  const [status, setStatus] = useState('ACTIVE');
  const [chapter, setChapter] = useState(0);
  const [totalChapters, setTotalChapters] = useState(0);
  const gameOver = status !== 'ACTIVE';

  // Store narration history for the current adventure.
  const [history, setHistory] = useState([]);
  const [viewedTurn, setViewedTurn] = useState(0);

  const latestTurn = history.length - 1;
  const currentEntry = history[viewedTurn];

  // Audio states
  const [audioLoading, setAudioLoading] = useState(false);
  const [isPlaying, setIsPlaying] = useState(false);
  const [audioError, setAudioError] = useState('');

  // Image generation states
  const [imageLoading, setImageLoading] = useState(false);
  const [imageError, setImageError] = useState('');
  const [generatedImages, setGeneratedImages] = useState({});
  const [imageWindow, setImageWindow] = useState(null);
  const currentImageKey = `${sessionId}-${viewedTurn}`;
  const currentImage = generatedImages[currentImageKey];
  const activeSceneRef = useRef(currentImageKey);
  useEffect(() => {
    activeSceneRef.current = currentImageKey;
    setImageWindow((previous) => previous?.key === currentImageKey ? previous : null);
    setImageError('');
  }, [currentImageKey]);

  const audioRef = useRef(null);
  const audioUrlRef = useRef(null);
  const audioRequestRef = useRef(null);

  const imageUrlsRef = useRef([]);
  const imageRequestRef = useRef(null);

  async function startNewAdventure() {
    stopNarration();

    if (loading || imageLoading) return;

    setLoading(true);

    try {
      const response = await fetch(
        'http://localhost:8080/api/game/new',
        { method: 'POST' }
      );

      if (!response.ok) {
        throw new Error(`Backend request failed: ${response.status}`);
      }

      const data = await response.json();

      clearGeneratedImages();

      setSessionId(data.sessionId);
      setAdventure(data);
      setAction('');
      setStory(data.openingScene);
      setStatus(data.status);
      setChapter(data.chapter);
      setTotalChapters(data.totalChapters);

      // Opening scene is Turn 0.
      setHistory([
        {
          turn: 0,
          playerAction: null,
          narration: data.openingScene,
          segments: data.segments,
        },
      ]);
      setViewedTurn(0);
    } catch (error) {
      console.error('Adventure API error:', error);
      setStory('Unable to generate a new adventure.');
    } finally {
      setLoading(false);
    }
  }

  async function submitAction() {
    stopNarration();

    if (!action.trim() || loading || !sessionId || gameOver) return;

    const submittedAction = action.trim();
    setLoading(true);

    try {
      const response = await fetch(
        'http://localhost:8080/api/game/action',
        {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
          },
          body: JSON.stringify({
            sessionId,
            action: submittedAction,
          }),
        }
      );

      if (!response.ok) {
        throw new Error(`Backend request failed: ${response.status}`);
      }

      const data = await response.json();

      // Add the new narration without removing earlier turns.
      const nextTurn = history.length;

      setHistory((previous) => [
        ...previous,
        {
          turn: nextTurn,
          playerAction: submittedAction,
          narration: data.narration,
          segments: data.segments,
        },
      ]);

      setViewedTurn(nextTurn);
      setStory(data.narration);
      setStatus(data.status);
      setChapter(data.chapter);
      setTotalChapters(data.totalChapters);
      setAction('');
    } catch (error) {
      console.error('Game API error:', error);
      setStory('Unable to connect to the game server.');
    } finally {
      setLoading(false);
    }
  }

  function previousTurn() {
    setViewedTurn((turn) => Math.max(0, turn - 1));
  }

  function nextTurn() {
    setViewedTurn((turn) => Math.min(latestTurn, turn + 1));
  }

  // Arrow keys navigate history unless the player is typing
  useEffect(() => {
    function handleKeyDown(event) {
      const tag = event.target?.tagName;

      if (
        tag === 'INPUT' ||
        tag === 'TEXTAREA' ||
        event.ctrlKey ||
        event.altKey ||
        event.metaKey
      ) {
        return;
      }

      if (event.key === 'Escape') {
        setImageWindow(null);
        return;
      }

      if (event.key === 'ArrowUp') {
        event.preventDefault();
        previousTurn();
      } else if (event.key === 'ArrowDown') {
        event.preventDefault();
        nextTurn();
      }
    }

    window.addEventListener('keydown', handleKeyDown);

    return () => {
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [latestTurn]);

  useEffect(() => {
    stopNarration();
    setAudioError('');

    return () => {
      stopNarration();
    };
  }, [viewedTurn, sessionId]);

  // Clean up image requests and URLs when leaving the page.
  useEffect(() => {
    return () => {
      if (imageRequestRef.current) {
        imageRequestRef.current.abort();
        imageRequestRef.current = null;
      }

      imageUrlsRef.current.forEach((url) => {
        URL.revokeObjectURL(url);
      });

      imageUrlsRef.current = [];
    };
  }, []);

  function stopNarration() {
    if (audioRequestRef.current) {
      audioRequestRef.current.abort();
      audioRequestRef.current = null;
    }

    if (audioRef.current) {
      audioRef.current.pause();
      audioRef.current = null;
    }

    if (audioUrlRef.current) {
      URL.revokeObjectURL(audioUrlRef.current);
      audioUrlRef.current = null;
    }

    setAudioLoading(false);
    setIsPlaying(false);
  }


  async function playNarration(entry) {
    if (!entry?.narration || audioRequestRef.current) return;
    stopNarration();
    setAudioError('');
    const controller = new AbortController();
    audioRequestRef.current = controller;
    const segments = entry.segments?.length ? entry.segments : [
      { text: entry.narration, voiceId: 'NARRATOR' }
    ];

    try {
      for (const segment of segments) {
        if (controller.signal.aborted) return;
        setAudioLoading(true);
        const response = await fetch('http://localhost:8080/api/tts/generate', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ text: segment.text, voiceId: segment.voiceId }),
          signal: controller.signal,
        });
        if (!response.ok) throw new Error(`TTS request failed: ${response.status}`);
        const blob = await response.blob();
        if (controller.signal.aborted) return;
        const url = URL.createObjectURL(blob);
        audioUrlRef.current = url;
        const audio = new Audio(url);
        audioRef.current = audio;
        setAudioLoading(false);
        setIsPlaying(true);
        await new Promise((resolve, reject) => {
          const abort = () => finish();
          function finish(error) {
            controller.signal.removeEventListener('abort', abort);
            audio.onended = null;
            audio.onerror = null;
            if (error) reject(error); else resolve();
          }
          controller.signal.addEventListener('abort', abort, { once: true });
          audio.onended = () => finish();
          audio.onerror = () => finish(new Error('Audio playback failed'));
          audio.play().catch(finish);
        });
        if (controller.signal.aborted) return;
        URL.revokeObjectURL(url);
        audioUrlRef.current = null;
        audioRef.current = null;
      }
    } catch (error) {
      if (!controller.signal.aborted) {
        console.error('Audio generation error:', error);
        setAudioError('Unable to play narration.');
      }
    } finally {
      if (audioRequestRef.current === controller) stopNarration();
    }
  }


  function clearGeneratedImages() {
    // Release generated image URLs from browser memory.
    imageUrlsRef.current.forEach((url) => {
      URL.revokeObjectURL(url);
    });

    imageUrlsRef.current = [];
    setGeneratedImages({});
    setImageWindow(null);
    setImageError('');
  }


  async function generateImage(text, turn) {
    if (!text || imageLoading || imageRequestRef.current) return;

    const key = `${sessionId}-${turn}`;
    if (generatedImages[key]) {
      setImageWindow({ key, turn, minimized: false });
      return;
    }

    setImageLoading(true);
    setImageError('');

    const controller = new AbortController();
    imageRequestRef.current = controller;

    try {
      const response = await fetch(
        'http://localhost:8080/api/image/generate',
        {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
          },
          body: JSON.stringify({ text }),
          signal: controller.signal,
        }
      );

      if (!response.ok) {
        throw new Error(`Image request failed: ${response.status}`);
      }

      // Convert the response into a displayable image.
      const imageBlob = await response.blob();

      if (controller.signal.aborted) return;

      const imageUrl = URL.createObjectURL(imageBlob);
      imageUrlsRef.current.push(imageUrl);

      // Associate the generated image with its adventure and turn.
      setGeneratedImages((previous) => ({
        ...previous,
        [key]: imageUrl,
      }));

      if (activeSceneRef.current === key) {
        setImageWindow({ key, turn, minimized: false });
      }

    } catch (error) {
      if (!controller.signal.aborted) {
        console.error('Image generation error:', error);
        if (activeSceneRef.current === key) setImageError('Unable to generate image.');
      }
    } finally {
      if (imageRequestRef.current === controller) {
        imageRequestRef.current = null;
        setImageLoading(false);
      }
    }
  }


  return (
    <div className="dashboard">
      <nav className="navbar">
        <div className="navbar-logo">GenAI Adventure</div>

        <button
          className="new-adventure-button"
          onClick={startNewAdventure}
          disabled={loading || imageLoading}
        >
          {loading && !sessionId
            ? 'Generating...'
            : 'New Adventure'}
        </button>
      </nav>

      <div className="main">
        <div className="user-card">
          <div className="adventure-heading">
            <h2>
              {adventure ? adventure.title : 'Your Adventure'}
            </h2>

            {history.length > 0 && (
              <span className="turn-number">
                Chapter {chapter} of {totalChapters} · Turn {viewedTurn}
              </span>
            )}
          </div>

          <div className="story-content">
            {currentEntry ? (
              <>
                {currentEntry.playerAction && (
                  <p className="previous-action">
                    &gt; {currentEntry.playerAction}
                  </p>
                )}

                <p>{currentEntry.narration}</p>

                {gameOver && viewedTurn === latestTurn && (
                  <p className="game-over-banner">
                    {status === 'WON' ? '~ The End ~' : '~ Game Over ~'}
                  </p>
                )}
              </>
            ) : (
              <p>{story}</p>
            )}
          </div>


          {currentEntry && (
            <div className="audio-controls">

              <button
                onClick={() => playNarration(currentEntry)}
                disabled={audioLoading || isPlaying || loading}
              >
                {audioLoading ? 'Generating audio...' : '▶ Listen'}
              </button>

              <button
                onClick={stopNarration}
                disabled={!isPlaying && !audioLoading}
              >
                ■ Stop
              </button>

              {audioError && (
                <span className="audio-error">
                  {audioError}
                </span>
              )}

            </div>
          )}


          {currentEntry && (
            <div className="image-controls">
              <button
                onClick={() => generateImage(currentEntry.narration, viewedTurn)}
                disabled={!currentImage && (imageLoading || loading)}
              >
                {currentImage ? 'View Image' : imageLoading ? 'Generating image...' : 'Generate Image'}
              </button>

              {imageError && (
                <span className="image-error">
                  {imageError}
                </span>
              )}

            </div>
          )}


          {history.length > 0 && (
            <div className="history-controls">
              <button
                onClick={previousTurn}
                disabled={viewedTurn === 0}
              >
                ← Previous
              </button>

              <span>
                Turn {viewedTurn} of {latestTurn}
              </span>

              <button
                onClick={nextTurn}
                disabled={viewedTurn === latestTurn}
              >
                Next →
              </button>
            </div>
          )}

          <div className="player-input">
            <input
              type="text"
              value={action}
              onChange={(event) => setAction(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  submitAction();
                }
              }}
              placeholder={
                gameOver
                  ? 'Adventure over. Start a new adventure.'
                  : 'What would you like to do?'
              }
              disabled={loading || !sessionId || gameOver}
            />

            <button
              onClick={submitAction}
              disabled={
                loading || !sessionId || gameOver || !action.trim()
              }
            >
              {loading ? 'Thinking...' : 'Submit'}
            </button>
          </div>
        </div>
      </div>
      {imageWindow && imageWindow.key === currentImageKey && generatedImages[imageWindow.key] && (
        <section className={`illustration-window${imageWindow.minimized ? ' is-minimized' : ''}`} aria-label={`Scene illustration, turn ${imageWindow.turn}`}>
          <div className="illustration-titlebar">
            <span>Scene Illustration — Turn {imageWindow.turn}</span>
            <div className="illustration-window-actions">
              <button
                type="button"
                aria-label={imageWindow.minimized ? 'Restore illustration' : 'Minimize illustration'}
                aria-expanded={!imageWindow.minimized}
                onClick={() => setImageWindow((previous) => previous ? { ...previous, minimized: !previous.minimized } : null)}
              >
                {imageWindow.minimized ? '□' : '−'}
              </button>
              <button type="button" aria-label="Close illustration" onClick={() => setImageWindow(null)}>×</button>
            </div>
          </div>
          {!imageWindow.minimized && (
            <div className="illustration-body">
              <img className="scene-image" src={generatedImages[imageWindow.key]} alt={`Generated illustration for turn ${imageWindow.turn}`} />
            </div>
          )}
        </section>
      )}
    </div>
  );
}
