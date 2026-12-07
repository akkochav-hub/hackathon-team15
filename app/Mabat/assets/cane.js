// Mirrors ISight AlertManager and VibeByte. An absent reading never certifies a clear path.
function caneLevel(previous, cm) {
    if (cm == null) return 0
    if (cm < (previous === 3 ? 95 : 80)) return 3
    return cm <= (previous ? 165 : 150) ? 2 : 0
}

let boardLevel = 0, voiceLock = 0, boardLast = 0, lastNotice = 0, lastRank = 0
let hazardUntil = 0, emergencyUntil = 0, boardTimer = 0
function boardStart(on) {
    caneEnabled.disabled = on
    if (!on || !caneEnabled.checked) return
    boardLabel.textContent = 'מתחבר למקל…'
    Cane.start()
    boardTimer = setInterval(() => {
        if (boardLast && Date.now() - boardLast > 1000) caneReading(null)
    }, 250)
}
function boardStop() {
    clearInterval(boardTimer)
    Cane.stop()
    boardLevel = voiceLock = boardLast = hazardUntil = emergencyUntil = lastNotice = lastRank = 0
    boardLabel.textContent = ''
    caneEnabled.disabled = false
}
function caneReading(row) {
    const now = Date.now()
    if (!row) {
        boardLast = boardLevel = 0
        Cane.front(0)
        if (now >= emergencyUntil) boardLabel.textContent = 'המקל לא מחובר • זיהוי מצלמה בלבד'
        return
    }
    boardLast = now
    const [cm, button] = row
    const previous = boardLevel
    boardLevel = caneLevel(previous, cm)
    Cane.front(now < hazardUntil ? 3 : boardLevel)
    if (button === 'sos') {
        emergencyUntil = now + 6000
        voiceLock = now + 2200
        AndroidVoice.speak('לחצן מצוקה נלחץ. לא נשלחה הודעה')
    }
    boardLabel.textContent = now < emergencyUntil ? 'מצוקה • לא נשלחה הודעה' :
        cm == null ? 'המקל מחובר • אין מדידה' : 'חיישן קדמי • ' + cm + ' ס״מ'
    if (now < hazardUntil || (now < voiceLock && !(boardLevel === 3 && lastRank !== 3 && now >= emergencyUntil))) return
    const repeat = button === 'short'
    if (repeat || (boardLevel && (previous !== boardLevel || lastRank !== boardLevel)
        && (lastRank !== boardLevel || now - lastNotice >= 4000))) {
        const text = boardLevel === 3 ? 'זהירות, מכשול קרוב לפניך' :
            boardLevel === 2 ? 'שים לב, החיישן מזהה מכשול לפניך' :
            active && now - fresh < 3000 ? active : 'אין התרעה עדכנית'
        AndroidVoice.speak(text)
        voiceLock = now + 1700
        lastNotice = now
        lastRank = boardLevel
    } else if (button === 'long' && !boardLevel && !busy) inspect(false)
}
