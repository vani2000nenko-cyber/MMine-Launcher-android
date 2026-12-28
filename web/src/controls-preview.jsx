import React, { useState } from 'react';
import { createRoot } from 'react-dom/client';
import MobileControls from './MobileControls.jsx';
import './controls-preview.css';

// Standalone preview of the touch overlay (npm run dev:controls).
// This is NOT the game: it only shows the layout and the emitted actions.
function App() {
  const [log, setLog] = useState([]);
  const onControl = (action, pressed) => {
    setLog((lines) => [...lines.slice(-7), `${action}: ${pressed ? 'нажато' : 'отпущено'}`]);
  };
  return (
    <div className="preview-scene">
      <div className="preview-hud" aria-hidden="true">
        <span className="preview-hearts">♥♥♥♥♥♥♥♥♥♥</span>
        <span className="preview-hunger">🍗🍗🍗🍗🍗🍗🍗🍗🍗🍗</span>
      </div>
      <MobileControls onControl={onControl} />
      <div className="preview-log" aria-live="polite">
        {log.length === 0 ? 'Нажмите кнопки — здесь появятся действия.' : log.map((line, i) => <div key={i}>{line}</div>)}
      </div>
      <p className="preview-note">
        Предпросмотр раскладки управления (как на скриншоте). Сердечки и голод — игровой HUD, в оверлее их нет.
        В игре ввод обрабатывает нативный контроллер Zalith.
      </p>
    </div>
  );
}

createRoot(document.getElementById('root')).render(<App />);
