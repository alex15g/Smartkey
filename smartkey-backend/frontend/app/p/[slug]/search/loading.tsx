import { Skeleton, SkeletonGroup } from "@/components/ui/Skeleton";

//only this route has a loading screen: a root one would turn real 404 pages into 200 responses
export default function SearchLoading() {
  return <main className="container py-10 md:py-14">
    <SkeletonGroup rows={2} className="max-w-xl" />
    <div className="mt-8 grid gap-6 md:grid-cols-2 lg:grid-cols-3" aria-hidden="true">
      {[0, 1, 2].map((index) => <div key={index} className="card">
        <Skeleton className="aspect-[4/3] w-full rounded-none" />
        <div className="grid gap-3 p-5"><Skeleton className="h-6 w-2/3" /><Skeleton className="h-4 w-full" /><Skeleton className="h-4 w-1/2" /></div>
      </div>)}
    </div>
  </main>;
}
