const form = document.querySelector("#chart-filters");
const status = document.querySelector("#status");
const chart = document.querySelector("#chart");
const temperatureColor = "#d33";
const humidityColor = "#2673c9";

function localDateTimeValue(date) {
    const adjusted = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
    return adjusted.toISOString().slice(0, 16);
}

function setDefaultRange() {
    const now = new Date();
    const weekAgo = new Date(now.getTime() - 7 * 24 * 60 * 60 * 1000);
    document.querySelector("#from").value = localDateTimeValue(weekAgo);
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

function makeTrace(points, type, showLegend = true, dottedGap = false) {
    const isTemperature = type === "TEMPERATURE";
    return {
        x: points.map(point => point.time),
        y: points.map(point => point.plottedValue),
        customdata: points.map(point => point.value),
        type: "scatter",
        mode: dottedGap ? "lines" : "lines+markers",
        name: isTemperature ? "Temperature" : "Humidity",
        yaxis: isTemperature ? "y" : "y2",
        showlegend: showLegend,
        hoverinfo: dottedGap ? "skip" : undefined,
        connectgaps: false,
        marker: { size: dottedGap ? 0 : 2 },
        line: {
            color: isTemperature ? temperatureColor : humidityColor,
            width: 1.5,
            dash: dottedGap ? "dot" : "solid"
        },
        hovertemplate: isTemperature
            ? "%{x|%Y-%m-%d %H:%M:%S UTC}<br>Temperature: %{customdata:.1f} °C<extra></extra>"
            : "%{x|%Y-%m-%d %H:%M:%S UTC}<br>Humidity: %{customdata:.1f}%<extra></extra>"
    };
}

function makeSeriesTraces(points, type) {
    if (points.length === 0) return [];
    const traces = [];
    let run = [points[0]];
    let legendPending = true;
    for (let index = 1; index < points.length; index++) {
        const previous = points[index - 1];
        const current = points[index];
        const gapMillis = Date.parse(current.time) - Date.parse(previous.time);
        if (gapMillis > 5 * 60 * 1000) {
            traces.push(makeTrace(run, type, legendPending));
            legendPending = false;
            traces.push(makeTrace([previous, current], type, false, true));
            run = [current];
        } else {
            run.push(current);
        }
    }
    traces.push(makeTrace(run, type, legendPending));
    return traces;
}

async function loadChart(event) {
    event.preventDefault();
    const button = form.querySelector("button");
    const selectedTypes = [...form.querySelectorAll("input[name='type']:checked")].map(input => input.value);
    const sf = Number(document.querySelector("#sf").value);
    const deviceId = document.querySelector("#deviceId").value;
    if (!deviceId) {
        status.textContent = "No device or weather station has stored measurements yet.";
        status.className = "error";
        return;
    }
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
        from: new Date(document.querySelector("#from").value).toISOString(),
        to: new Date(document.querySelector("#to").value).toISOString(),
        types: selectedTypes.join(","),
        sf: String(sf),
        deviceId
    });
    button.disabled = true;
    status.className = "";
    status.textContent = "Loading measurements…";
    try {
        const response = await fetch(`/api/chart/data?${query}`);
        if (!response.ok) throw new Error(`Chart request failed (${response.status}).`);
        const points = await response.json();
        if (points.length === 0) {
            await Plotly.purge(chart);
            status.textContent = "No measurements found for this range.";
            return;
        }

        const temperature = points.filter(point => point.type === "TEMPERATURE");
        const humidity = points.filter(point => point.type === "HUMIDITY");
        const traces = [];
        if (selectedTypes.includes("TEMPERATURE")) traces.push(...makeSeriesTraces(temperature, "TEMPERATURE"));
        if (selectedTypes.includes("HUMIDITY")) traces.push(...makeSeriesTraces(humidity, "HUMIDITY"));
        const temperatureRange = paddedRange(temperature.map(point => point.plottedValue), 2);
        const humidityRange = paddedRange(humidity.map(point => point.plottedValue), 5);
        const times = points.map(point => Date.parse(point.time));
        const firstTime = Math.min(...times);
        const lastTime = Math.max(...times);
        const showHourlyTicks = lastTime - firstTime < 2 * 24 * 60 * 60 * 1000;
        const tickInterval = showHourlyTicks ? 60 * 60 * 1000 : 24 * 60 * 60 * 1000;
        const firstTick = Math.ceil(firstTime / tickInterval) * tickInterval;

        await Plotly.react(chart, traces, {
            title: { text: "Temperature / Humidity", x: 0.5 },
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
                tickformat: showHourlyTicks ? "%H:%M" : "%Y-%m-%d",
                showgrid: showHourlyTicks,
                gridcolor: "#e5e7eb",
                griddash: "dot",
                showspikes: true,
                spikemode: "across",
                spikesnap: "cursor",
                spikecolor: "#667085",
                spikethickness: 1
            },
            yaxis: {
                title: { text: "Temperature", font: { color: temperatureColor } },
                tickfont: { color: temperatureColor },
                range: temperatureRange,
                showgrid: true,
                gridcolor: "#e5e7eb",
                zeroline: false
            },
            yaxis2: {
                title: { text: "Humidity", font: { color: humidityColor } },
                tickfont: { color: humidityColor },
                ticksuffix: "%",
                range: humidityRange,
                overlaying: "y",
                side: "right",
                tickmode: "auto",
                showgrid: false,
                zeroline: false
            }
        }, {
            responsive: true,
            displaylogo: false,
            modeBarButtonsToRemove: ["lasso2d", "select2d"]
        });
        status.textContent = `${points.length} measurements loaded. Hover over a trace to inspect readings.`;
    } catch (error) {
        status.textContent = error.message || "Unable to load chart data.";
        status.className = "error";
    } finally {
        button.disabled = false;
    }
}

form.addEventListener("submit", loadChart);

async function initializeChart() {
    setDefaultRange();
    const select = document.querySelector("#deviceId");
    select.disabled = true;
    status.textContent = "Loading available devices and stations…";
    try {
        const response = await fetch("/api/chart/devices");
        if (!response.ok) throw new Error(`Device list request failed (${response.status}).`);
        const deviceIds = await response.json();
        select.replaceChildren(...deviceIds.map(deviceId => {
            const option = document.createElement("option");
            option.value = deviceId;
            option.textContent = deviceId;
            return option;
        }));
        if (deviceIds.length === 0) {
            status.textContent = "No device or weather station has stored measurements yet.";
            return;
        }
        select.disabled = false;
        await loadChart(new Event("submit", { cancelable: true }));
    } catch (error) {
        status.textContent = error.message || "Unable to load available devices and stations.";
        status.className = "error";
    }
}

initializeChart();
