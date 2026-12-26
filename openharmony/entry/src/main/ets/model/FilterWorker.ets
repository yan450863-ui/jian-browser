import { filterTasks, Transfer } from './TransferRows';

@Concurrent
export function filteredIds(items: Transfer[], query: string, status: string, type: number, sort: number): string[] {
  return filterTasks(items, query, status, type, sort).map((item: Transfer) => item.id);
}
