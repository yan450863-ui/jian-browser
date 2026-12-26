import { http } from '@kit.NetworkKit';
import { OpenHarmonyRelease, parseRelease, UPDATE_API, UPDATE_LIMIT, UPDATE_URL } from './UpdateFeed';

export async function githubRelease(): Promise<OpenHarmonyRelease> {
  // GitHub's contents endpoint serves the same file if the raw host is unreachable.
  for (const url of [UPDATE_URL, UPDATE_API]) {
    const request = http.createHttp();
    try {
      const response = await request.request(url, {
        method: http.RequestMethod.GET, expectDataType: http.HttpDataType.STRING,
        header: { 'Accept': url === UPDATE_API ? 'application/vnd.github.raw+json' : 'application/json',
          'User-Agent': 'JianBrowser-OpenHarmony', 'Cache-Control': 'no-cache' },
        usingCache: false, maxLimit: UPDATE_LIMIT, connectTimeout: 5000, readTimeout: 7000
      });
      if (response.responseCode === 200 && typeof response.result === 'string') {
        return parseRelease(response.result);
      }
    } catch {
      // An unavailable or malformed response cannot establish that the app is current.
    } finally {
      request.destroy();
    }
  }
  throw new Error('GitHub unavailable');
}
