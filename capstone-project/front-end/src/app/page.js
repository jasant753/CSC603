'use client';

import { useState } from 'react';

export default function DashboardPage() {
  const [story, setStory] = useState(
    'Click New Adventure to begin your journey.'
  );

  // Player input and loading state
  const [action, setAction] = useState('');
  const [loading, setLoading] = useState(false);

  // New: adventure information
  const [sessionId, setSessionId] = useState(null);
  const [adventure, setAdventure] = useState(null);

  async function startNewAdventure() {
    if (loading) return;

    setLoading(true);

    try {
      const response = await fetch(
        'http://localhost:8080/api/game/new',
        {
          method: 'POST'
        }
      );

      if (!response.ok) {
        throw new Error(`Backend request failed: ${response.status}`);
      }

      const data = await response.json();

      setSessionId(data.sessionId);
      setAdventure(data);
      setAction('');

      setStory(
        'Your adventure begins. What would you like to do?'
      );

    } catch (error) {
      console.error('Adventure API error:', error);
      setStory('Unable to generate a new adventure.');

    } finally {
      setLoading(false);
    }
  }

  // Process player action

  async function submitAction() {
    if (!action.trim() || loading || !sessionId) return;

    setLoading(true);

    try {
      const response = await fetch(
        'http://localhost:8080/api/game/action',
        {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json'
          },
          body: JSON.stringify({
            sessionId: sessionId,
            action: action
          })
        }
      );

      if (!response.ok) {
        throw new Error(`Backend request failed: ${response.status}`);
      }

      const data = await response.json();

      setStory(data.narration);
      setAction('');

    } catch (error) {
      console.error('Game API error:', error);
      setStory('Unable to connect to the game server.');

    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="dashboard">
      <nav className="navbar">
        <div className="navbar-logo">
          GenAI Adventure
        </div>
      </nav>

      <div className="main">

        <div className="user-card">
          <h2>
            {adventure ? adventure.title : 'Your Adventure'}
          </h2>

          {adventure && (
            <div className="adventure-info">
              <p>
                <strong>Objective:</strong> {adventure.objective}
              </p>

              <p>{adventure.motivation}</p>
            </div>
          )}

          <p>{story}</p>

          <button
            className="new-adventure-button"
            onClick={startNewAdventure}
            disabled={loading}
          >
            {loading ? 'Please wait...' : 'New Adventure'}
          </button>


          <div className="player-input">
            <input
              type="text"
              value={action}
              onChange={(e) => setAction(e.target.value)}
              placeholder="What would you like to do?"
              disabled={loading}
            />

            <button
              onClick={submitAction}
              disabled={loading || !sessionId}
            >
              {loading ? 'Thinking...' : 'Submit'}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}



