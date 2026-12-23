// Requests to the mod. The header is what the bridge asks for (see BridgeRequests in the mod).
const HEADERS = {'X-Pantograph': '1'};

export class ApiError extends Error {
	constructor(status, message) {
		super(message);
		this.status = status;
	}
}

async function send(path, options) {
	const response = await fetch('/v1/' + path, options);
	const json = await response.json();
	if (!response.ok) {
		throw new ApiError(response.status, json.error);
	}
	return json;
}

export const get = path => send(path, {headers: HEADERS});

export const post = (path, body) => send(path, {
	method: 'POST',
	headers: {...HEADERS, 'Content-Type': 'application/json'},
	body: JSON.stringify(body)
});

/** The image with the block icons, as a Blob. */
export async function icons() {
	const response = await fetch('/v1/map/icons.png', {headers: HEADERS});
	if (!response.ok) {
		throw new ApiError(response.status, 'No icons');
	}
	return response.blob();
}

/** A tile's image as a Blob; null with the status if there is none. */
export async function tile(layer, key, signal) {
	const response = await fetch(`/v1/map/tiles/${encodeURIComponent(layer)}/${key.z}/${key.x}/${key.y}`, {headers: HEADERS, signal});
	return {status: response.status, blob: response.ok ? await response.blob() : null};
}
