import java.util.*;
public class QueueSimulation {
    enum Policy { FIFO, STRICT, WEIGHTED }
    record Job(int id, long arrival, int service, boolean priority) {}
    record Result(double meanWait, long maxWait, double priorityWait, double normalWait, int count) {}
    static Result simulate(List<Job> input, Policy policy, int normalQuota) {
        if(normalQuota<1) throw new IllegalArgumentException("quota");
        var jobs=new ArrayList<>(input); var ids=new HashSet<Integer>();
        for(var j:jobs) if(j.arrival()<0 || j.service()<1 || !ids.add(j.id())) throw new IllegalArgumentException("job");
        jobs.sort(Comparator.comparingLong(Job::arrival).thenComparingInt(Job::id));
        var normal=new ArrayDeque<Job>(); var priority=new ArrayDeque<Job>();
        long now=0, max=0; double total=0,pwait=0,nwait=0; int pcount=0,ncount=0,i=0,streak=0;
        while(i<jobs.size() || !normal.isEmpty() || !priority.isEmpty()) {
            if(normal.isEmpty() && priority.isEmpty()) now=Math.max(now,jobs.get(i).arrival());
            while(i<jobs.size() && jobs.get(i).arrival()<=now){var j=jobs.get(i++);(j.priority()?priority:normal).add(j);}
            boolean takeP=!priority.isEmpty() && (normal.isEmpty() || switch(policy){
                case FIFO -> Comparator.comparingLong(Job::arrival).thenComparingInt(Job::id).compare(priority.peek(),normal.peek())<0;
                case STRICT -> true;
                case WEIGHTED -> streak>=normalQuota;
            });
            var j=takeP?priority.remove():normal.remove(); long wait=now-j.arrival(); total+=wait; max=Math.max(max,wait);
            if(takeP){pwait+=wait;pcount++;streak=0;}else{nwait+=wait;ncount++;streak=Math.min(normalQuota,streak+1);}
            now=Math.addExact(now,j.service());
        }
        return new Result(jobs.isEmpty()?0:total/jobs.size(),max,pcount==0?Double.NaN:pwait/pcount,ncount==0?Double.NaN:nwait/ncount,jobs.size());
    }
    public static void main(String[] args){var rng=new Random(42);var jobs=new ArrayList<Job>();long arrival=0;for(int i=0;i<1000;i++){arrival+=rng.nextInt(5);jobs.add(new Job(i,arrival,1+rng.nextInt(5),rng.nextInt(4)==0));}for(var p:Policy.values())System.out.println(p+" "+simulate(jobs,p,2));}
}
