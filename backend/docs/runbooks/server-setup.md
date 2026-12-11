# Runbook: production server setup (AWS, one instance)

Do this once, top to bottom. About an hour. Commands run on the server unless marked **laptop**.

## 0. Decisions already made

| What | Choice | Why |
|---|---|---|
| Region | `af-south-1` (Cape Town) | closest AWS region to Kampala (~60–80 ms vs ~150–200 ms to Europe). It is an **opt-in** region: enable it under *Account → AWS Regions* first. |
| Instance | `t3.medium` (2 vCPU, 4 GiB), x86_64 | JVM ~1.5 GiB + Postgres ~1 GiB + headroom. Our image is built for x86_64; Graviton (`t4g`, cheaper) needs an arm64 image build, which can come later. |
| OS | Ubuntu Server **26.04 LTS** | Same Ubuntu release as our container base image; supported until 2031. (Updated from the 24.04 in O5: 26.04.1 is out and stable.) |
| Disk | 30 GiB `gp3`, **encrypted** | Postgres data, images, local backups. |
| Address | an Elastic IP | survives instance stop/start, so DNS never breaks. |

## 1. AWS console

1. **Key pair** (EC2 → Key pairs): create `sobola-admin` (ed25519). Keep the `.pem` in your password manager.
2. **Security group** `sobola-web`, inbound:
   - 22/tcp from **your IP only** (update it when your IP changes)
   - 80/tcp and 443/tcp from anywhere (443/udp too, for HTTP/3)

   *Concept:* the security group is a firewall **outside** the server. Unlike `ufw`, Docker cannot
   bypass it, so it is the layer that really protects the box.
3. **IAM role** `sobola-server` for EC2 with one inline policy: `s3:PutObject` on
   `arn:aws:s3:::<backup-bucket>/*` (and `s3:ListBucket` + `s3:GetObject` only if you will run the
   restore drill from the server). Attach it to the instance.

   *Concept:* an **instance role** gives the server temporary, automatically rotated credentials.
   No access key is ever written to disk, so there is nothing to leak. The backup script's `aws`
   CLI picks the role up by itself; leave the key fields in `backup.env` empty.
4. Launch the instance (Ubuntu 26.04, t3.medium, the key pair, the security group, the role,
   30 GiB gp3 encrypted). Allocate an **Elastic IP** and associate it.
5. Optional but cheap: *Data Lifecycle Manager* daily EBS snapshots, kept 7 days. A second,
   independent backup layer (whole disk).

## 2. DNS

At your registrar (once `sobolarent.com` is bought): `A  api.sobolarent.com → <Elastic IP>`.
Caddy obtains the certificate automatically on first start once this resolves.

## 3. Harden the server

```bash
# laptop
ssh -i sobola-admin.pem ubuntu@<elastic-ip>

sudo apt update && sudo apt full-upgrade -y
sudo apt install -y unattended-upgrades fail2ban ufw age awscli
sudo dpkg-reconfigure -plow unattended-upgrades       # automatic security updates: Yes

# A dedicated, non-admin user that owns and runs the app.
sudo adduser --disabled-password --gecos "" deploy
sudo mkdir -p /home/deploy/.ssh
sudo cp ~/.ssh/authorized_keys /home/deploy/.ssh/
sudo chown -R deploy:deploy /home/deploy/.ssh && sudo chmod 700 /home/deploy/.ssh

# SSH: keys only, no root login.
sudo tee /etc/ssh/sshd_config.d/90-sobola.conf >/dev/null <<'EOF'
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
EOF
sudo systemctl reload ssh

# Host firewall (second layer behind the security group).
sudo ufw default deny incoming && sudo ufw default allow outgoing
sudo ufw allow 22/tcp && sudo ufw allow 80/tcp && sudo ufw allow 443
sudo ufw enable
```

*Concept:* **Docker-published ports bypass ufw.** That is why only Caddy publishes ports in
`compose.prod.yml`; Postgres and the app publish none and are reachable only on Docker's private
networks.

## 4. Docker

Install Docker Engine from Docker's official apt repository (docs.docker.com → *Install Docker
Engine on Ubuntu*), then:

```bash
sudo usermod -aG docker deploy
```

*Concept:* membership of the `docker` group is **root-equivalent** (it can start a container that
mounts `/`). Give it to `deploy` only, never to a shared account.

Log in to GitHub Container Registry so the server can pull our private image. On GitHub create a
*fine-grained* or classic token with **read:packages only**, then as `deploy`:

```bash
echo "<token>" | docker login ghcr.io -u edrine23 --password-stdin
```

## 5. Application files

```bash
# laptop, from the repository root
scp -r deploy/* deploy@<elastic-ip>:/opt/sobola/      # create /opt/sobola owned by deploy first

# server, as deploy
cd /opt/sobola
cp .env.prod.example .env.prod && chmod 600 .env.prod
nano .env.prod          # fill every password (openssl rand -hex 32) and the JWT secret
chmod +x deploy.sh backup/*.sh postgres/init/*.sh
```

## 6. First deploy

Merge `dev` into `main` so CI publishes an image, take its commit sha from the Actions run, then:

```bash
ssh deploy@<elastic-ip> /opt/sobola/deploy.sh <commit-sha>
curl https://api.sobolarent.com/healthz        # {"status":"UP"}
```

Then set up backups: `docs/runbooks/backup-and-restore.md`, and an external uptime monitor
(UptimeRobot / Better Stack, free) on `https://api.sobolarent.com/healthz`.
