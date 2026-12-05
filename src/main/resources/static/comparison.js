const form = document.querySelector("#comparison-filters");
const status = document.querySelector("#status");
const stationInfo = document.querySelector("#station-info");
const chart = document.querySelector("#chart");
const colors = { TEMPERATURE: "#d33", HUMIDITY: "#2673c9" };

function localDateTimeValue(date) {
    const adjusted = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
    return adjusted.toISOString().slice(0, 16);
}

function setDefaultRange() {
    const now = new Date();
    document.querySelector("#from").value = localDateTimeValue(new Date(now.getTime() - 7 * 24 * 60 * 60 * 1000));
    document.querySelector("#to").value = localDateTimeValue(now);
}

function paddedRange(values, minimumRange) {
    if (values.length === 0) return undefined;
    let min = Math.min(...values);
    let max = Math.max(...values);
    if (max - min < minimumRange) {
        const midpoint = (min + max) / 2;
        min = midpoint - minimumRange / 2;
        max = midpoint + minimumRange / 2;
    } else {
        const padding = (max - min) * 0.05;
        min -= padding;
        max += padding;
    }
    return [min, max];
}

function median(values) {
    if (values.length === 0) return 0;
    const sorted = [...values].sort((a, b) => a - b);
    const middle = Math.floor(sorted.length / 2);
    return sorted.length % 2 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
}

function makeTrace(points, type, source, stationName, dashedGap = false) {
    const isTemperature = type === "TEMPERATURE";
    const sourceName = source === "SENSIBO" ? "Sensibo" : `ARPAV ${stationName}`;
    return {
        x: points.map(point => point.time),
        y: points.map(point => point.plottedValue),
        customdata: points.map(point => point.value),
        type: "scatter",
        mode: "lines+markers",
        name: `${sourceName} ${isTemperature ? "Temperature" : "Humidity"}`,
        showlegend: !dashedGap,
        hoverinfo: dashedGap ? "skip" : undefined,
        connectgaps: false,
        marker: { size: dashedGap ? 0 : 2 },
        yaxis: isTemperature ? "y" : "y2",
        line: {
            color: colors[type],
            width: source === "SENSIBO" ? 1.5 : 1.5,
            dash: dashedGap ? "dot" : (source === "SENSIBO" ? "solid" : "dash")
        },
        hovertemplate: isTemperature
            ? `%{x|%Y-%m-%d %H:%M:%S UTC}<br>${sourceName} temperature: %{customdata:.1f} °C<extra></extra>`
            : `%{x|%Y-%m-%d %H:%M:%S UTC}<br>${sourceName} humidity: %{customdata:.1f}%<extra></extra>`
    };
}

function seriesTraces(points, type, source, stationName) {
    if (points.length === 0) return [];
    const ordered = [...points].sort((a, b) => Date.parse(a.time) - Date.parse(b.time));
    const deltas = ordered.slice(1).map((point, i) => Date.parse(point.time) - Date.parse(ordered[i].time)).filter(delta => delta > 0);
    const normalInterval = median(deltas) || 5 * 60 * 1000;
    const gapThreshold = normalInterval * 1.5;
    const traces = [];
    let run = [ordered[0]];
    for (let index = 1; index < ordered.length; index++) {
        const previous = ordered[index - 1];
        const current = ordered[index];
        if (Date.parse(current.time) - Date.parse(previous.time) > gapThreshold) {
            traces.push(makeTrace(run, type, source, stationName));
            traces.push(makeTrace([previous, current], type, source, stationName, true));
            run = [current];
        } else {
            run.push(current);
        }
    }
    traces.push(makeTrace(run, type, source, stationName));
    return traces;
}

async function loadDevices() {
    const response = await fetch("/api/weather/comparison/devices");
    if (!response.ok) throw new Error(`Could not load configured devices (${response.status}).`);
    const ids = await response.json();
    const select = document.querySelector("#deviceId");
    select.replaceChildren(...ids.map(id => {
        const option = document.createElement("option");
        option.value = id;
        option.textContent = id;
        return option;
    }));
    if (ids.length === 0) throw new Error("No Sensibo devices are configured.");
}

async function loadComparison(event) {
    event.preventDefault();
    const button = form.querySelector("button");
    const selectedTypes = [...form.querySelectorAll("input[name='type']:checked")].map(input => input.value);
    const sf = Number(document.querySelector("#sf").value);
    if (selectedTypes.length === 0) {
        status.textContent = "Select at least one measurement type.";
        status.className = "error";
        return;
    }
    if (!Number.isInteger(sf) || sf < 0) {
        status.textContent = "Smooth factor must be a whole number of zero or greater.";
        status.className = "error";
        return;
    }

    const query = new URLSearchParams({
        deviceId: document.querySelector("#deviceId").value,
        from: new Date(document.querySelector("#from").value).toISOString(),
        to: new Date(document.querySelector("#to").value).toISOString(),
        types: selectedTypes.join(","),
        sf: String(sf)
    });
    button.disabled = true;
    status.className = "";
    status.textContent = "Loading comparison…";
    try {
        const response = await fetch(`/api/weather/comparison/data?${query}`);
        if (!response.ok) {
            const body = await response.json().catch(() => ({}));
            throw new Error(body.detail || body.message || `Comparison request failed (${response.status}).`);
        }
        const result = await response.json();
        const station = result.station;
        const stationName = station.name || `${station.provider}:${station.stationId}`;
        stationInfo.textContent = `Nearest station: ${stationName} (${station.provider}:${station.stationId}), ${station.distanceMeters.toFixed(0)} m away.`;
        const points = result.points;
        if (points.length === 0) {
            await Plotly.purge(chart);
            status.textContent = "No measurements found for this range. Public station data is saved by the poll profile; the observation cadence varies by station.";
            return;
        }

        const traces = [];
        for (const source of ["SENSIBO", station.provider]) {
            for (const type of ["TEMPERATURE", "HUMIDITY"]) {
                if (!selectedTypes.includes(type)) continue;
                traces.push(...seriesTraces(points.filter(point => point.source === source && point.type === type),
                    type, source, stationName));
            }
        }
        const temperature = points.filter(point => point.type === "TEMPERATURE").map(point => point.plottedValue);
        const humidity = points.filter(point => point.type === "HUMIDITY").map(point => point.plottedValue);
        const timestamps = points.map(point => Date.parse(point.time));
        const first = Math.min(...timestamps);
        const last = Math.max(...timestamps);
        const hourlyTicks = last - first < 2 * 24 * 60 * 60 * 1000;
        const tickInterval = hourlyTicks ? 60 * 60 * 1000 : 24 * 60 * 60 * 1000;
        const firstTick = Math.ceil(first / tickInterval) * tickInterval;

        await Plotly.react(chart, traces, {
            title: { text: "Sensibo / Public Weather Station", x: 0.5 },
            margin: { l: 78, r: 82, t: 55, b: 80 },
            hovermode: "x unified",
            hoverdistance: 20,
            showlegend: true,
            legend: { orientation: "h", x: 0.5, xanchor: "center", y: -0.2 },
            xaxis: {
                type: "date",
                title: { text: "Time (UTC)" },
                tick0: new Date(firstTick).toISOString(),
                dtick: tickInterval,
                tickformat: hourlyTicks ? "%H:%M" : "%Y-%m-%d",
                showgrid: hourlyTicks,
                gridcolor: "#e5e7eb",
                griddash: "dot",
                showspikes: true,
                spikemode: "across",
                spikesnap: "cursor",
                spikecolor: "#667085",
                spikethickness: 1
            },
            yaxis: {
                title: { text: "Temperature (°C)", font: { color: colors.TEMPERATURE } },
                tickfont: { color: colors.TEMPERATURE },
                range: paddedRange(temperature, 2),
                showgrid: true,
                gridcolor: "#e5e7eb",
                zeroline: false
            },
            yaxis2: {
                title: { text: "Humidity (%)", font: { color: colors.HUMIDITY } },
                tickfont: { color: colors.HUMIDITY },
                ticksuffix: "%",
                range: paddedRange(humidity, 5),
                overlaying: "y",
                side: "right",
                showgrid: false,
                zeroline: false
            }
        }, {
            responsive: true,
            displaylogo: false,
            modeBarButtonsToRemove: ["lasso2d", "select2d"]
        });
        const hasStationData = points.some(point => point.source === station.provider);
        status.textContent = `${points.length} measurements loaded. Hover over the chart to inspect readings.`
            + (hasStationData ? "" : " No saved public station observations in this range; make sure the poll profile is running.");
    } catch (error) {
        status.textContent = error.message || "Unable to load comparison data.";
        status.className = "error";
    } finally {
        button.disabled = false;
    }
}

async function initialize() {
    setDefaultRange();
    try {
        await loadDevices();
        form.addEventListener("submit", loadComparison);
        loadComparison(new Event("submit", { cancelable: true }));
    } catch (error) {
        status.textContent = error.message;
        status.className = "error";
    }
}

initialize();
