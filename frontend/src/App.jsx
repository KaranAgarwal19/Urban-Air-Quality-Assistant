import { useState, useEffect } from 'react';

const API_BASE = 'http://localhost:8081/api';

function getAqiBadgeColor(aqi) {
  if (aqi <= 50) return 'bg-emerald-100 text-emerald-800 border-emerald-300';
  if (aqi <= 100) return 'bg-lime-100 text-lime-800 border-lime-300';
  if (aqi <= 200) return 'bg-yellow-100 text-yellow-800 border-yellow-300';
  if (aqi <= 300) return 'bg-orange-100 text-orange-800 border-orange-300';
  if (aqi <= 400) return 'bg-red-100 text-red-800 border-red-300';
  return 'bg-purple-100 text-purple-800 border-purple-300';
}

export default function App() {
  const [city, setCity] = useState('Delhi');
  const [aqiData, setAqiData] = useState(null);
  const [loadingAqi, setLoadingAqi] = useState(false);
  const [error, setError] = useState('');

  const [commute, setCommute] = useState('Car');
  const [heating, setHeating] = useState('Gas / Wood');
  const [sensitivities, setSensitivities] = useState('Children & Elderly');
  const [recommendations, setRecommendations] = useState(null);
  const [loadingRecs, setLoadingRecs] = useState(false);

  const [question, setQuestion] = useState('');
  const [messages, setMessages] = useState([
    { role: 'assistant', text: 'Hi! Ask me anything about navigating winter smog, indoor air quality, or safe outdoor times for your family.' }
  ]);
  const [loadingChat, setLoadingChat] = useState(false);

  const fetchAqi = async (targetCity = city) => {
    setLoadingAqi(true);
    setError('');
    try {
      const res = await fetch(`${API_BASE}/aqi?city=${encodeURIComponent(targetCity)}`);
      const data = await res.json();
      if (!res.ok) throw new Error(data.error || 'Failed to fetch AQI');
      setAqiData(data);
    } catch (err) {
      setError(err.message);
    } finally {
      setLoadingAqi(false);
    }
  };

  useEffect(() => {
    fetchAqi('Delhi');
  }, []);

  const generateRecommendations = async (e) => {
    e.preventDefault();
    setLoadingRecs(true);
    try {
      const res = await fetch(`${API_BASE}/recommendations`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          city: aqiData?.city || city,
          usAqi: aqiData?.usAqi || 150,
          commute,
          heating,
          sensitivities
        })
      });
      const data = await res.json();
      setRecommendations(data);
    } catch (err) {
      setError('Could not load recommendations: ' + err.message);
    } finally {
      setLoadingRecs(false);
    }
  };

  const sendChat = async (e) => {
    e.preventDefault();
    if (!question.trim()) return;
    const userMsg = question.trim();
    setMessages((prev) => [...prev, { role: 'user', text: userMsg }]);
    setQuestion('');
    setLoadingChat(true);
    try {
      const res = await fetch(`${API_BASE}/chat`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          question: userMsg,
          city: aqiData?.city || city,
          usAqi: aqiData?.usAqi || 150
        })
      });
      const data = await res.json();
      setMessages((prev) => [...prev, { role: 'assistant', text: data.reply || data.error }]);
    } catch (err) {
      setMessages((prev) => [...prev, { role: 'assistant', text: 'Error contacting assistant.' }]);
    } finally {
      setLoadingChat(false);
    }
  };

  return (
    <div className="min-h-screen bg-slate-50">
      <header className="bg-white border-b border-slate-200 sticky top-0 z-10">
        <div className="max-w-6xl mx-auto px-4 py-4 flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-xl font-bold text-slate-900">Urban Air Quality Assistant</h1>
            <p className="text-sm text-slate-500">GenAI-powered guidance for families & communities</p>
          </div>
          <form
            onSubmit={(e) => {
              e.preventDefault();
              fetchAqi(city);
            }}
            className="flex gap-2"
          >
            <input
              type="text"
              value={city}
              onChange={(e) => setCity(e.target.value)}
              placeholder="Enter city (e.g. Delhi, Lahore, Beijing)"
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-sky-500"
            />
            <button
              type="submit"
              disabled={loadingAqi}
              className="px-4 py-2 bg-sky-600 text-white text-sm font-medium rounded-lg hover:bg-sky-700 disabled:opacity-50"
            >
              {loadingAqi ? 'Checking...' : 'Check AQI'}
            </button>
          </form>
        </div>
      </header>

      <main className="max-w-6xl mx-auto px-4 py-6 space-y-6">
        {error && (
          <div className="p-3 bg-red-50 border border-red-200 text-red-700 rounded-lg text-sm">
            {error}
          </div>
        )}

        {aqiData && (
          <section className="bg-white p-6 rounded-xl border border-slate-200 shadow-sm flex flex-wrap items-center justify-between gap-4">
            <div>
              <p className="text-sm text-slate-500">Live Air Quality</p>
              <h2 className="text-2xl font-bold text-slate-900">
                {aqiData.city}{aqiData.country ? `, ${aqiData.country}` : ''}
              </h2>
              <p className="text-xs text-slate-400 mt-1">
                Source: Open-Meteo Air Quality API (CPCB Indian AQI) • {aqiData.latitude?.toFixed(2)}, {aqiData.longitude?.toFixed(2)}
              </p>
            </div>
            <div className="flex items-center gap-6">
              <div className="text-center">
                <p className="text-xs text-slate-500 uppercase">Indian AQI</p>
                <p className="text-3xl font-extrabold text-slate-900">{aqiData.indianAqi}</p>
              </div>
              <div className="text-center">
                <p className="text-xs text-slate-500 uppercase">PM2.5</p>
                <p className="text-lg font-semibold text-slate-700">{aqiData.pm25} µg/m³</p>
              </div>
              <div className="text-center">
                <p className="text-xs text-slate-500 uppercase">PM10</p>
                <p className="text-lg font-semibold text-slate-700">{aqiData.pm10} µg/m³</p>
              </div>
              <span className={`px-3 py-1 rounded-full text-sm font-semibold border ${getAqiBadgeColor(aqiData.indianAqi)}`}>
                {aqiData.category}
              </span>
            </div>
          </section>
        )}

        <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
          <div className="lg:col-span-2 space-y-6">
            <form onSubmit={generateRecommendations} className="bg-white p-6 rounded-xl border border-slate-200 shadow-sm space-y-4">
              <h3 className="text-lg font-semibold text-slate-900">Tailor to Your Lifestyle</h3>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
                <div>
                  <label className="block text-xs font-medium text-slate-600 mb-1">Commute Mode</label>
                  <select
                    value={commute}
                    onChange={(e) => setCommute(e.target.value)}
                    className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
                  >
                    <option>Car</option>
                    <option>Public Transit</option>
                    <option>Two-Wheeler</option>
                    <option>Work from Home</option>
                  </select>
                </div>
                <div>
                  <label className="block text-xs font-medium text-slate-600 mb-1">Heating / Cooking</label>
                  <select
                    value={heating}
                    onChange={(e) => setHeating(e.target.value)}
                    className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
                  >
                    <option>Gas / Wood</option>
                    <option>Electric / Induction</option>
                    <option>Mixed</option>
                  </select>
                </div>
                <div>
                  <label className="block text-xs font-medium text-slate-600 mb-1">Health Sensitivities</label>
                  <select
                    value={sensitivities}
                    onChange={(e) => setSensitivities(e.target.value)}
                    className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
                  >
                    <option>Children & Elderly</option>
                    <option>Asthma / Respiratory</option>
                    <option>None</option>
                  </select>
                </div>
              </div>
              <button
                type="submit"
                disabled={loadingRecs}
                className="px-5 py-2.5 bg-emerald-600 text-white text-sm font-medium rounded-lg hover:bg-emerald-700 disabled:opacity-50"
              >
                {loadingRecs ? 'Generating Plan...' : 'Get Personalized Plan & Impact'}
              </button>
            </form>

            {recommendations && (
              <div className="space-y-4">
                {recommendations.impactSummary && (
                  <div className="p-4 bg-sky-50 border border-sky-200 rounded-xl text-sm text-sky-900">
                    <span className="font-semibold">Direct Impact: </span>
                    {recommendations.impactSummary}
                  </div>
                )}

                <RecommendationSection title="Low-Emission Daily Routines" items={recommendations.dailyRoutines} />
                <RecommendationSection title="Indoor Air Quality Hacks" items={recommendations.indoorHacks} />
                <RecommendationSection title="Sustainable Alternatives" items={recommendations.sustainableAlternatives} />
              </div>
            )}
          </div>

          <div className="bg-white rounded-xl border border-slate-200 shadow-sm flex flex-col h-[540px]">
            <div className="p-4 border-b border-slate-200">
              <h3 className="text-lg font-semibold text-slate-900">AI Smog Assistant</h3>
              <p className="text-xs text-slate-500">Grounded in {aqiData?.city || city} live AQI</p>
            </div>
            <div className="flex-1 overflow-y-auto p-4 space-y-3">
              {messages.map((m, idx) => (
                <div
                  key={idx}
                  className={`p-3 rounded-lg text-sm max-w-[90%] ${
                    m.role === 'user'
                      ? 'bg-sky-600 text-white ml-auto'
                      : 'bg-slate-100 text-slate-800 mr-auto'
                  }`}
                >
                  {m.text}
                </div>
              ))}
              {loadingChat && <p className="text-xs text-slate-400">Thinking...</p>}
            </div>
            <form onSubmit={sendChat} className="p-3 border-t border-slate-200 flex gap-2">
              <input
                type="text"
                value={question}
                onChange={(e) => setQuestion(e.target.value)}
                placeholder="Ask a question..."
                className="flex-1 px-3 py-2 border border-slate-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-sky-500"
              />
              <button
                type="submit"
                disabled={loadingChat}
                className="px-4 py-2 bg-sky-600 text-white text-sm font-medium rounded-lg hover:bg-sky-700 disabled:opacity-50"
              >
                Send
              </button>
            </form>
          </div>
        </div>
      </main>
    </div>
  );
}

function RecommendationSection({ title, items }) {
  if (!items || items.length === 0) return null;
  return (
    <div className="bg-white p-5 rounded-xl border border-slate-200 shadow-sm space-y-3">
      <h4 className="font-semibold text-slate-900">{title}</h4>
      <div className="space-y-3">
        {items.map((item, idx) => (
          <div key={idx} className="p-3 bg-slate-50 rounded-lg border border-slate-100">
            <p className="font-medium text-slate-900 text-sm">{item.title}</p>
            <p className="text-xs text-slate-600 mt-1">{item.description}</p>
            <p className="text-xs text-emerald-700 font-medium mt-1.5">Impact: {item.impact}</p>
          </div>
        ))}
      </div>
    </div>
  );
}
