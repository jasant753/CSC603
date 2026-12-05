
'use client';

import { useEffect, useState } from 'react';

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

  async function startNewAdventure() {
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
      setStatus(data.status);
      setChapter(data.chapter);
      setTotalChapters(data.totalChapters);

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
    </div>
  );
}
