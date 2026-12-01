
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

  // Store narration history for the current adventure.
  const [history, setHistory] = useState([]);
  const [viewedTurn, setViewedTurn] = useState(0);

  const latestTurn = history.length - 1;
  const currentEntry = history[viewedTurn];

  // Audio states
  const [audioLoading, setAudioLoading] = useState(false);
  const [isPlaying, setIsPlaying] = useState(false);
  const [audioError, setAudioError] = useState('');

  const audioRef = useRef(null);
  const audioUrlRef = useRef(null);
  const audioRequestRef = useRef(null);

  async function startNewAdventure() {
    stopNarration();

    if (loading) return;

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

      setSessionId(data.sessionId);
      setAdventure(data);
      setAction('');
      setStory(data.openingScene);

      // Opening scene is Turn 0.
      setHistory([
        {
          turn: 0,
          playerAction: null,
          narration: data.openingScene,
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

    if (!action.trim() || loading || !sessionId) return;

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
        },
      ]);

      setViewedTurn(nextTurn);
      setStory(data.narration);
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


  async function playNarration(text) {
    if (!text || audioLoading) return;

    stopNarration();
    setAudioLoading(true);
    setAudioError('');

    const controller = new AbortController();
    audioRequestRef.current = controller;

    try {
      const response = await fetch(
        'http://localhost:8080/api/tts/generate',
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
        throw new Error(`TTS request failed: ${response.status}`);
      }

      // Convert the response into browser-playable audio.
      const audioBlob = await response.blob();

      if (controller.signal.aborted) return;

      const audioUrl = URL.createObjectURL(audioBlob);
      audioUrlRef.current = audioUrl;

      const audio = new Audio(audioUrl);
      audioRef.current = audio;

      audio.onended = () => {
        if (audioRef.current === audio) {
          stopNarration();
        }
      };

      setIsPlaying(true);
      await audio.play();

    } catch (error) {
      if (!controller.signal.aborted) {
        console.error('Audio generation error:', error);
        stopNarration();
        setAudioError('Unable to play narration.');
      }
    } finally {
      if (audioRequestRef.current === controller) {
        audioRequestRef.current = null;
        setAudioLoading(false);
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
          disabled={loading}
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
                Turn {viewedTurn}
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
              </>
            ) : (
              <p>{story}</p>
            )}
          </div>


          {currentEntry && (
            <div className="audio-controls">

              <button
                onClick={() => playNarration(currentEntry.narration)}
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
              placeholder="What would you like to do?"
              disabled={loading || !sessionId}
            />

            <button
              onClick={submitAction}
              disabled={loading || !sessionId || !action.trim()}
            >
              {loading ? 'Thinking...' : 'Submit'}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
